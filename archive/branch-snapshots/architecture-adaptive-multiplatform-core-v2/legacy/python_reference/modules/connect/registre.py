"""Registre local d'appareils déclarés manuellement. Pas de contrôle distant."""
from __future__ import annotations
import json, re, uuid
from pathlib import Path
from datetime import datetime, timezone

BASE = Path(__file__).resolve().parents[2]
FICHIER = BASE / "data" / "appareils_connectes.json"
TYPES = {"android", "windows", "linux", "raspberry_pi", "arduino", "esp32"}
CAPACITES = {"statut", "telemetrie"}

def _charger():
    try:
        data = json.loads(FICHIER.read_text(encoding="utf-8"))
        return data if isinstance(data, list) else []
    except (OSError, ValueError):
        return []

def _sauver(data):
    FICHIER.parent.mkdir(parents=True, exist_ok=True)
    temp = FICHIER.with_suffix(".tmp")
    temp.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    temp.replace(FICHIER)

def lister():
    return _charger()

def enregistrer(nom, type_appareil, capacites=None):
    nom = str(nom or "").strip()
    type_appareil = str(type_appareil or "").strip().lower()
    if not re.fullmatch(r"[A-Za-zÀ-ÿ0-9 _.-]{2,60}", nom):
        raise ValueError("Nom invalide (2 à 60 caractères).")
    if type_appareil not in TYPES:
        raise ValueError("Type d'appareil non pris en charge.")
    if capacites is None:
        capacites = ["statut"]
    if not isinstance(capacites, list) or not capacites or any(c not in CAPACITES for c in capacites):
        raise ValueError("Seules les capacités statut et telemetrie sont déclarables.")
    appareils = _charger()
    if any(a.get("nom", "").casefold() == nom.casefold() for a in appareils):
        raise ValueError("Un appareil porte déjà ce nom.")
    item = {
        "id": str(uuid.uuid4()), "nom": nom, "type": type_appareil,
        "capacites_declarees": sorted(set(capacites)),
        "etat": "enregistre_non_appaire", "acces": "aucune_commande_distante",
        "date_enregistrement": datetime.now(timezone.utc).isoformat(),
    }
    appareils.append(item)
    _sauver(appareils)
    return item

def retirer(identifiant):
    appareils = _charger()
    nouveaux = [a for a in appareils if a.get("id") != identifiant]
    if len(nouveaux) == len(appareils):
        return False
    _sauver(nouveaux)
    return True
