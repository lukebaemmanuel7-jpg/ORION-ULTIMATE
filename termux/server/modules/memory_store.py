"""Mémoire personnelle locale ORION, chiffrée au repos et consultable."""
from __future__ import annotations

import binascii
import hashlib
import hmac
import os
import re
import sqlite3
import unicodedata
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from cryptography.exceptions import InvalidTag

from modules.paths import MEMORY_DIR
from modules.security_gateway.gateway import encrypt_text, decrypt_text, _data_key

DB_PATH = MEMORY_DIR / "orion_memory.sqlite3"
AD_TITLE = b"orion-memory-title-v1"
AD_CONTENT = b"orion-memory-content-v1"
AD_CATEGORY = b"orion-memory-category-v1"
AD_SOURCE = b"orion-memory-source-v1"
MAX_CONTENT = 5000
MAX_SCAN = 1000
STOPWORDS = {
    "alors", "avec", "cela", "ceci", "dans", "depuis", "des", "donc",
    "elle", "elles", "est", "et", "eux", "faire", "fait", "ici", "ils",
    "je", "la", "le", "les", "leur", "lui", "mais", "me", "mes", "moi",
    "mon", "ne", "nos", "notre", "nous", "ou", "par", "pas", "pour",
    "que", "quel", "quelle", "quels", "quelles", "qui", "sa", "se",
    "ses", "son", "sur", "ta", "te", "tes", "toi", "ton", "tu", "un",
    "une", "vos", "votre", "vous", "y",
}


def _fingerprint(content: str) -> str:
    """Empreinte HMAC non testable par dictionnaire sans la clé locale."""
    derived_key = hmac.new(
        _data_key(), b"orion-memory-fingerprint-key-v2", hashlib.sha256
    ).digest()
    return hmac.new(
        derived_key, _normalize(content).encode("utf-8"), hashlib.sha256
    ).hexdigest()


def _now() -> str:
    return datetime.now(timezone.utc).isoformat()


def _normalize(value: str) -> str:
    decomposed = unicodedata.normalize("NFD", str(value))
    plain = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return plain.lower()


@contextmanager
def _db():
    MEMORY_DIR.mkdir(parents=True, exist_ok=True)
    try:
        MEMORY_DIR.chmod(0o700)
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
        db.execute("""
            CREATE TABLE IF NOT EXISTS memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fingerprint TEXT NOT NULL UNIQUE,
                title TEXT NOT NULL,
                content TEXT NOT NULL,
                category TEXT NOT NULL,
                source TEXT NOT NULL,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                fingerprint_version INTEGER NOT NULL DEFAULT 1
            )
        """)
        columns = {
            row["name"] for row in db.execute("PRAGMA table_info(memories)")
        }
        if "fingerprint_version" not in columns:
            db.execute(
                "ALTER TABLE memories ADD COLUMN fingerprint_version INTEGER NOT NULL DEFAULT 1"
            )
        db.execute("CREATE INDEX IF NOT EXISTS idx_memories_updated ON memories(updated_at)")
        # Migration non destructive : les anciennes empreintes SHA-256 sont
        # remplacées par des HMAC dérivés de la clé locale après déchiffrement.
        legacy_rows = db.execute(
            "SELECT id, content FROM memories WHERE fingerprint_version=1"
        ).fetchall()
        for row in legacy_rows:
            try:
                plain_content = decrypt_text(row["content"], AD_CONTENT)
            except (InvalidTag, ValueError, UnicodeDecodeError, binascii.Error):
                # Préserver les souvenirs altérés sans bloquer l'ouverture.
                continue
            keyed = _fingerprint(plain_content)
            collision = db.execute(
                "SELECT 1 FROM memories WHERE fingerprint=? AND id<>?",
                (keyed, row["id"]),
            ).fetchone()
            if collision:
                continue
            db.execute(
                "UPDATE memories SET fingerprint=?, fingerprint_version=2 WHERE id=?",
                (keyed, row["id"]),
            )
        # Valider séparément la migration avant de céder la connexion.
        # Certaines opérations (ex. memoriser) ouvrent ensuite leur propre
        # transaction BEGIN IMMEDIATE; elles ne doivent pas hériter d'une
        # transaction implicite créée par les UPDATE de migration.
        db.commit()
        yield db
        db.commit()
    except Exception:
        db.rollback()
        raise
    finally:
        db.close()


def _decrypt_row_fields(row, fields: tuple[str, ...]) -> dict | None:
    """Déchiffre une ligne isolément ; une ligne altérée ne bloque pas toute la mémoire."""
    decryptors = {
        "title": AD_TITLE,
        "content": AD_CONTENT,
        "category": AD_CATEGORY,
        "source": AD_SOURCE,
    }
    values = {}
    try:
        for field in fields:
            values[field] = decrypt_text(row[field], decryptors[field])
    except (InvalidTag, ValueError, UnicodeDecodeError, binascii.Error):
        # Isoler les données altérées, mais ne jamais masquer une clé absente/invalide.
        return None
    return values


def memoriser(contenu: str, titre: str = "", categorie: str = "general",
              source: str = "conversation") -> dict:
    if not isinstance(contenu, str):
        return {"status": "error", "error": "Le contenu doit être du texte."}
    contenu = contenu.strip()
    titre = str(titre or "").strip()[:120]
    categorie = str(categorie or "general").strip()[:40]
    source = str(source or "conversation").strip()[:40]
    if len(contenu) < 5 or len(contenu) > MAX_CONTENT:
        return {"status": "error", "error": "Le contenu doit contenir entre 5 et 5000 caractères."}

    fingerprint = _fingerprint(contenu)
    now = _now()
    encrypted_title = encrypt_text(titre or "Souvenir ORION", AD_TITLE)
    encrypted_content = encrypt_text(contenu, AD_CONTENT)
    encrypted_category = encrypt_text(categorie, AD_CATEGORY)
    encrypted_source = encrypt_text(source, AD_SOURCE)

    with _db() as db:
        # Verrouiller avant la lecture : deux requêtes concurrentes portant
        # sur le même souvenir ne doivent pas tenter deux INSERT simultanés.
        db.execute("BEGIN IMMEDIATE")
        existing = db.execute(
            "SELECT id FROM memories WHERE fingerprint=?", (fingerprint,)
        ).fetchone()
        if existing:
            db.execute(
                "UPDATE memories SET title=?, content=?, category=?, source=?, updated_at=? WHERE id=?",
                (encrypted_title, encrypted_content, encrypted_category, encrypted_source, now, existing["id"]),
            )
            return {"status": "success", "id": existing["id"], "updated": True}
        cursor = db.execute(
            "INSERT INTO memories(fingerprint,title,content,category,source,created_at,updated_at,fingerprint_version) "
            "VALUES(?,?,?,?,?,?,?,2)",
            (fingerprint, encrypted_title, encrypted_content, encrypted_category, encrypted_source, now, now),
        )
        return {"status": "success", "id": cursor.lastrowid, "updated": False}


def rechercher(question: str, limite: int = 5) -> list[dict]:
    if not isinstance(question, str):
        return []
    terms = [
        term for term in re.findall(r"\w+", _normalize(question))
        if len(term) > 1 and term not in STOPWORDS
    ]
    if not terms:
        return []
    try:
        limite = max(1, min(int(limite), 10))
    except (TypeError, ValueError):
        limite = 5

    with _db() as db:
        rows = db.execute(
            "SELECT id,title,content,category,source,created_at FROM memories "
            "ORDER BY updated_at DESC LIMIT ?", (MAX_SCAN,)
        ).fetchall()

    matches = []
    for row in rows:
        decoded = _decrypt_row_fields(row, ("title", "content", "category", "source"))
        if decoded is None:
            continue
        title = decoded["title"]
        content = decoded["content"]
        searchable = _normalize(title + " " + content)
        counts = [
            len(re.findall(r"\b" + re.escape(term) + r"\b", searchable))
            for term in terms
        ]
        coverage = sum(1 for count in counts if count)
        score = coverage * 10 + sum(counts)
        if score:
            item = dict(row)
            item.update(decoded)
            item["score"] = score
            item["coverage"] = coverage
            matches.append(item)

    matches.sort(key=lambda item: (item["score"], item["updated_at"]), reverse=True)
    return matches[:limite]


def lister(limite: int = 50) -> list[dict]:
    try:
        limite = max(1, min(int(limite), 100))
    except (TypeError, ValueError):
        limite = 50
    with _db() as db:
        rows = db.execute(
            "SELECT id,title,content,category,source,created_at,updated_at "
            "FROM memories ORDER BY updated_at DESC LIMIT ?", (limite,)
        ).fetchall()
    result = []
    for row in rows:
        decoded = _decrypt_row_fields(row, ("title", "content", "category", "source"))
        if decoded is None:
            continue
        item = dict(row)
        item.update(decoded)
        result.append(item)
    return result


def fusionner(contenu: str, titre: str = "", categorie: str = "general",
             source: str = "android-sync") -> dict:
    """Ajoute un souvenir importé sans écraser ses métadonnées locales existantes."""
    if not isinstance(contenu, str):
        return {"status": "error", "error": "Le contenu doit être du texte."}
    contenu = contenu.strip()
    titre = str(titre or "").strip()[:120]
    categorie = str(categorie or "general").strip()[:40]
    source = str(source or "android-sync").strip()[:40]
    if len(contenu) < 5 or len(contenu) > MAX_CONTENT:
        return {"status": "error", "error": "Le contenu doit contenir entre 5 et 5000 caractères."}
    fingerprint = _fingerprint(contenu)
    now = _now()
    encrypted_title = encrypt_text(titre or "Souvenir ORION", AD_TITLE)
    encrypted_content = encrypt_text(contenu, AD_CONTENT)
    encrypted_category = encrypt_text(categorie, AD_CATEGORY)
    encrypted_source = encrypt_text(source, AD_SOURCE)
    with _db() as db:
        db.execute("BEGIN IMMEDIATE")
        existing = db.execute(
            "SELECT id FROM memories WHERE fingerprint=?", (fingerprint,)
        ).fetchone()
        if existing:
            return {"status": "success", "id": existing["id"],
                    "updated": False, "already_present": True}
        cursor = db.execute(
            "INSERT INTO memories(fingerprint,title,content,category,source,created_at,updated_at,fingerprint_version) "
            "VALUES(?,?,?,?,?,?,?,2)",
            (fingerprint, encrypted_title, encrypted_content,
             encrypted_category, encrypted_source, now, now),
        )
        return {"status": "success", "id": cursor.lastrowid,
                "updated": False, "already_present": False}


def exporter(limite: int = 500) -> list[dict]:
    """Exporte uniquement les souvenirs personnels, jamais l'historique de chat."""
    try:
        limite = max(1, min(int(limite), 500))
    except (TypeError, ValueError):
        limite = 200
    with _db() as db:
        rows = db.execute(
            "SELECT id,title,content,category,source,created_at,updated_at "
            "FROM memories ORDER BY updated_at DESC LIMIT ?", (limite,)
        ).fetchall()
    result = []
    for row in rows:
        decoded = _decrypt_row_fields(
            row, ("title", "content", "category", "source")
        )
        if decoded is None:
            continue
        item = {"id": row["id"], "created_at": row["created_at"],
                "updated_at": row["updated_at"]}
        item.update(decoded)
        result.append(item)
    return result


def supprimer(identifiant: int) -> bool:
    try:
        identifiant = int(identifiant)
    except (TypeError, ValueError):
        return False
    with _db() as db:
        cursor = db.execute("DELETE FROM memories WHERE id=?", (identifiant,))
        return cursor.rowcount == 1


def health() -> dict:
    with _db() as db:
        count = db.execute("SELECT COUNT(*) FROM memories").fetchone()[0]
    return {"status": "ready", "count": count, "encryption": "AES-256-GCM"}
