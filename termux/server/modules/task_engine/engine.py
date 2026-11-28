"""Planificateur local et prudent d'ORION 2.6.

Il décompose les demandes en étapes explicites et conserve leur état.
Il ne lance jamais d'action externe : toute action à effet de bord doit
être exécutée par un adaptateur dédié après autorisation de l'utilisateur.
"""
from __future__ import annotations
import json
import os
import re
import sqlite3
import uuid
import unicodedata
from datetime import datetime, timezone
from pathlib import Path
from contextlib import contextmanager
from modules.security_gateway.gateway import encrypt_text, decrypt_text
from modules.paths import TASKS_DIR

VERSION = "2.6.0"
MAX_REQUEST = 4000
MAX_STEPS = 12
BASE = Path(__file__).resolve().parents[2]
DB_PATH = TASKS_DIR / "orion_tasks.db"

# Mots qui indiquent un effet externe, irréversible ou sensible.
_SIDE_EFFECT = re.compile(
    r"\b(envoie|envoyer|publie|publier|supprime|supprimer|efface|effacer|achete|acheter|commande|commander|paie|payer|transfere|transferer|" 
    r"installe|desinstalle|modifie|partage|contacte|appelle|deploie)\b", re.I
)
_PRIVATE = re.compile(r"\b(mot de passe|code pin|cle privee|numero de carte|cvv)\b", re.I)


def _now():
    return datetime.now(timezone.utc).isoformat()


def _normaliser_securite(value: str) -> str:
    """Normalise accents et casse avant les contrôles de sécurité lexicaux."""
    decomposed = unicodedata.normalize("NFD", str(value))
    plain = "".join(
        char for char in decomposed
        if unicodedata.category(char) != "Mn"
    )
    return plain.lower()


@contextmanager
def _db():
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    try:
        os.chmod(DB_PATH.parent, 0o700)
    except OSError:
        pass
    db = sqlite3.connect(DB_PATH, timeout=15)
    try:
        os.chmod(DB_PATH, 0o600)
    except OSError:
        pass
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA busy_timeout=15000")
    try:
        db.execute("""CREATE TABLE IF NOT EXISTS tasks (
            id TEXT PRIMARY KEY, request TEXT NOT NULL, status TEXT NOT NULL,
            plan_json TEXT NOT NULL, created_at TEXT NOT NULL, updated_at TEXT NOT NULL
        )""")
        yield db
        db.commit()
    except Exception:
        db.rollback()
        raise
    finally:
        db.close()


def _split_steps(request: str):
    # Priorité aux étapes explicites de la demande, sinon plan générique contextualisé.
    chunks = re.split(r"\s*(?:;|\n|\b puis \b|\b ensuite \b|\b enfin \b)\s*", request, flags=re.I)
    chunks = [re.sub(r"^[\s,.:;-]+|[\s,.:;-]+$", "", c) for c in chunks]
    chunks = [c for c in chunks if len(c) >= 3]
    if len(chunks) <= 1:
        low = _normaliser_securite(request)
        if _SIDE_EFFECT.search(low):
            chunks = ["Vérifier les éléments nécessaires et les autorisations", request]
            return chunks[:MAX_STEPS]
        if any(w in low for w in ("apprends", "enseigne", "cours", "formation")):
            chunks = ["Identifier le niveau et les objectifs", "Organiser les notions dans un ordre progressif", "Présenter les explications et exemples", "Vérifier la compréhension avec des exercices"]
        elif any(w in low for w in ("compare", "comparaison", "choisir", "meilleur")):
            chunks = ["Définir les critères de comparaison", "Rassembler les informations disponibles", "Comparer les options selon les critères", "Présenter les avantages, limites et incertitudes"]
        elif any(w in low for w in ("recherche", "trouve", "etudie", "étudie", "analyse")):
            chunks = ["Clarifier le périmètre de la recherche", "Rassembler les informations et leurs sources", "Évaluer la fiabilité et les contradictions", "Synthétiser les résultats et les limites"]
        else:
            chunks = ["Comprendre le résultat attendu et les contraintes", "Préparer une méthode et les ressources nécessaires", "Réaliser les étapes autorisées", "Vérifier le résultat et signaler les limites"]
    return chunks[:MAX_STEPS]


def planifier(request: str):
    if not isinstance(request, str):
        return {"status": "error", "error": "La demande doit être du texte."}
    request = request.strip()
    if not request or len(request) > MAX_REQUEST:
        return {"status": "error", "error": "Demande vide ou trop longue."}
    normalized_request = _normaliser_securite(request)
    if _PRIVATE.search(normalized_request):
        return {"status": "blocked", "reason": "La demande semble contenir une donnée d'authentification ou financière sensible."}
    steps = []
    for i, text in enumerate(_split_steps(request), 1):
        external = bool(_SIDE_EFFECT.search(_normaliser_securite(text)))
        steps.append({
            "step": i, "description": text,
            "status": "awaiting_user_approval" if external else "planned",
            "requires_approval": external,
            "execution": "not_executed"
        })
    plan = {
        "id": uuid.uuid4().hex,
        "request": request,
        "status": "awaiting_approval" if any(s["requires_approval"] for s in steps) else "planned",
        "steps": steps,
        "safety": {
            "external_actions_executed": False,
            "approval_required": any(s["requires_approval"] for s in steps),
            "note": "Un plan n'exécute aucune action. Les opérations externes nécessitent un adaptateur autorisé et une confirmation explicite."
        },
        "created_at": _now()
    }
    with _db() as db:
        db.execute("INSERT INTO tasks VALUES (?, ?, ?, ?, ?, ?)",
                   (plan["id"], encrypt_text(request, b"orion-task-request"), plan["status"], encrypt_text(json.dumps(plan, ensure_ascii=False), b"orion-task-plan"), plan["created_at"], plan["created_at"]))
    return {"status": "success", "plan": plan}


def confirmer(task_id: str, step: int | None = None, confirmed: bool = False):
    if not confirmed:
        return {"status": "confirmation_required", "message": "Une confirmation explicite est nécessaire."}
    if not isinstance(task_id, str) or not re.fullmatch(r"[a-f0-9]{32}", task_id):
        return {"status": "error", "error": "Identifiant de tâche invalide."}
    with _db() as db:
        row = db.execute("SELECT plan_json FROM tasks WHERE id=?", (task_id,)).fetchone()
        if not row:
            return {"status": "not_found"}
        plan = json.loads(decrypt_text(row["plan_json"], b"orion-task-plan"))
        targets = [s for s in plan["steps"] if s["requires_approval"] and (step is None or s["step"] == step)]
        if not targets:
            return {"status": "no_pending_approval"}
        for item in targets:
            item["status"] = "approved_not_executed"
        pending = any(s["requires_approval"] and s["status"] == "awaiting_user_approval" for s in plan["steps"])
        plan["status"] = "awaiting_approval" if pending else "approved_not_executed"
        plan["safety"]["approval_required"] = pending
        now = _now()
        db.execute("UPDATE tasks SET status=?, plan_json=?, updated_at=? WHERE id=?",
                   (plan["status"], encrypt_text(json.dumps(plan, ensure_ascii=False), b"orion-task-plan"), now, task_id))
    return {"status": "success", "plan": plan, "message": "Autorisation enregistrée. Aucune action externe n'a été exécutée."}


def lister(limit: int = 20):
    try:
        limit = max(1, min(100, int(limit)))
    except (TypeError, ValueError):
        limit = 20
    with _db() as db:
        rows = db.execute("SELECT plan_json FROM tasks ORDER BY created_at DESC LIMIT ?", (limit,)).fetchall()
    return [json.loads(decrypt_text(r["plan_json"], b"orion-task-plan")) for r in rows]


def health():
    return {"version": VERSION, "status": "ready", "features": [
        "decomposition_de_taches", "plans_persistants", "approbation_des_effets_externes",
        "aucune_execution_externe_automatique", "validation_des_entrees"
    ]}
