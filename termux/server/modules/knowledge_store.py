"""Base de connaissances documentaire ORION, séparée des souvenirs personnels."""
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
from urllib.parse import urlsplit

from cryptography.exceptions import InvalidTag
from modules.paths import KNOWLEDGE_DIR
from modules.security_gateway.gateway import encrypt_text, decrypt_text, _data_key

DB_PATH = KNOWLEDGE_DIR / "orion_knowledge.sqlite3"
AD_TITLE = b"orion-knowledge-title-v1"
AD_CONTENT = b"orion-knowledge-content-v1"
AD_URL = b"orion-knowledge-url-v1"
MAX_CONTENT = 20000
MAX_SCAN = 1000
STOPWORDS = {"avec", "dans", "des", "est", "les", "pour", "que", "qui", "sur", "une", "the", "and", "for", "with"}


def _normalize(value: str) -> str:
    plain = unicodedata.normalize("NFD", str(value).lower())
    return "".join(ch for ch in plain if unicodedata.category(ch) != "Mn")


def _fingerprint(source_url: str, title: str, content: str = "") -> str:
    key = hmac.new(_data_key(), b"orion-knowledge-fingerprint-v1", hashlib.sha256).digest()
    source = source_url.strip()
    if source.startswith(("http://", "https://")):
        identity = source.lower()
    else:
        # Plusieurs entrées locales peuvent partager la source et le titre.
        # Inclure le contenu évite qu'une synchronisation écrase une autre note.
        identity = source.lower() + "|" + _normalize(title) + "|" + _normalize(content)
    return hmac.new(key, identity.encode("utf-8"), hashlib.sha256).hexdigest()


@contextmanager
def _db():
    KNOWLEDGE_DIR.mkdir(parents=True, exist_ok=True, mode=0o700)
    try:
        os.chmod(KNOWLEDGE_DIR, 0o700)
    except OSError:
        pass
    db = sqlite3.connect(DB_PATH, timeout=15)
    try:
        try:
            os.chmod(DB_PATH, 0o600)
        except OSError:
            pass
        db.row_factory = sqlite3.Row
        db.execute("PRAGMA busy_timeout=15000")
        db.execute("""
            CREATE TABLE IF NOT EXISTS knowledge (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fingerprint TEXT NOT NULL UNIQUE,
                title TEXT NOT NULL,
                content TEXT NOT NULL,
                source_url TEXT NOT NULL,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )
        """)
        db.execute("CREATE INDEX IF NOT EXISTS idx_knowledge_updated ON knowledge(updated_at)")
        # Fermer toute transaction éventuelle de création du schéma avant
        # que les opérations d'écriture ouvrent explicitement BEGIN IMMEDIATE.
        db.commit()
        yield db
        db.commit()
    except Exception:
        db.rollback()
        raise
    finally:
        db.close()


def enregistrer(title: str, content: str, source_url: str) -> dict:
    if not isinstance(title, str) or not 1 <= len(title.strip()) <= 160:
        return {"status": "error", "error": "Titre de connaissance invalide."}
    if not isinstance(content, str) or not 5 <= len(content.strip()) <= MAX_CONTENT:
        return {"status": "error", "error": "Le contenu doit contenir entre 5 et 20000 caractères."}
    if not isinstance(source_url, str) or len(source_url) > 2048:
        return {"status": "error", "error": "Source invalide."}
    source_url = source_url.strip() or "local:unknown"
    if not source_url.startswith("local:"):
        try:
            parsed = urlsplit(source_url)
            valid_port = parsed.port is None or 1 <= parsed.port <= 65535
        except ValueError:
            return {"status": "error", "error": "La source doit être une URL HTTP ou HTTPS valide."}
        if (parsed.scheme not in {"http", "https"} or not parsed.hostname
                or parsed.username or parsed.password or not valid_port):
            return {"status": "error", "error": "La source doit être une URL HTTP ou HTTPS valide."}
    title = title.strip()
    content = content.strip()
    source_url = source_url.strip()
    fingerprint = _fingerprint(source_url, title, content)
    now = datetime.now(timezone.utc).isoformat()
    with _db() as db:
        db.execute("BEGIN IMMEDIATE")
        existing = db.execute("SELECT id FROM knowledge WHERE fingerprint=?", (fingerprint,)).fetchone()
        encrypted = (
            encrypt_text(title, AD_TITLE),
            encrypt_text(content, AD_CONTENT),
            encrypt_text(source_url, AD_URL),
        )
        if existing:
            db.execute(
                "UPDATE knowledge SET title=?,content=?,source_url=?,updated_at=? WHERE id=?",
                (*encrypted, now, existing["id"]),
            )
            return {"status": "success", "id": existing["id"], "updated": True}
        cursor = db.execute(
            "INSERT INTO knowledge(fingerprint,title,content,source_url,created_at,updated_at) VALUES(?,?,?,?,?,?)",
            (fingerprint, *encrypted, now, now),
        )
        return {"status": "success", "id": cursor.lastrowid, "updated": False}


def fusionner(title: str, content: str, source_url: str = "local:android-sync") -> dict:
    """Importe une référence sans écraser une référence Termux déjà présente."""
    if not isinstance(title, str) or not 1 <= len(title.strip()) <= 160:
        return {"status": "error", "error": "Titre de connaissance invalide."}
    if not isinstance(content, str) or not 5 <= len(content.strip()) <= MAX_CONTENT:
        return {"status": "error", "error": "Le contenu doit contenir entre 5 et 20000 caractères."}
    if not isinstance(source_url, str) or len(source_url) > 2048:
        return {"status": "error", "error": "Source invalide."}
    source_url = source_url.strip() or "local:android-sync"
    if not source_url.startswith("local:"):
        try:
            parsed = urlsplit(source_url)
            valid_port = parsed.port is None or 1 <= parsed.port <= 65535
        except ValueError:
            return {"status": "error", "error": "La source doit être une URL HTTP ou HTTPS valide."}
        if (parsed.scheme not in {"http", "https"} or not parsed.hostname
                or parsed.username or parsed.password or not valid_port):
            return {"status": "error", "error": "La source doit être une URL HTTP ou HTTPS valide."}
    title, content = title.strip(), content.strip()
    fingerprint = _fingerprint(source_url, title, content)
    now = datetime.now(timezone.utc).isoformat()
    encrypted = (
        encrypt_text(title, AD_TITLE),
        encrypt_text(content, AD_CONTENT),
        encrypt_text(source_url, AD_URL),
    )
    with _db() as db:
        db.execute("BEGIN IMMEDIATE")
        existing = db.execute("SELECT id FROM knowledge WHERE fingerprint=?", (fingerprint,)).fetchone()
        if existing:
            return {"status": "success", "id": existing["id"], "already_present": True}
        cursor = db.execute(
            "INSERT INTO knowledge(fingerprint,title,content,source_url,created_at,updated_at) VALUES(?,?,?,?,?,?)",
            (fingerprint, *encrypted, now, now),
        )
        return {"status": "success", "id": cursor.lastrowid, "already_present": False}


def exporter(limite: int = 500) -> list[dict]:
    try:
        limite = max(1, min(int(limite), 500))
    except (TypeError, ValueError):
        limite = 200
    with _db() as db:
        rows = db.execute(
            "SELECT id,title,content,source_url,created_at,updated_at FROM knowledge ORDER BY updated_at DESC LIMIT ?",
            (limite,),
        ).fetchall()
    return [item for row in rows if (item := _decode(row)) is not None]


def _decode(row) -> dict | None:
    try:
        return {
            "id": row["id"],
            "title": decrypt_text(row["title"], AD_TITLE),
            "content": decrypt_text(row["content"], AD_CONTENT),
            "source_url": decrypt_text(row["source_url"], AD_URL),
            "created_at": row["created_at"],
            "updated_at": row["updated_at"],
        }
    except (InvalidTag, ValueError, UnicodeDecodeError, binascii.Error):
        return None


def rechercher(query: str, limite: int = 10) -> list[dict]:
    if not isinstance(query, str):
        return []
    terms = [term for term in re.findall(r"\w+", _normalize(query)) if len(term) > 1 and term not in STOPWORDS]
    if not terms:
        return []
    try:
        limite = max(1, min(int(limite), 20))
    except (TypeError, ValueError):
        limite = 10
    with _db() as db:
        rows = db.execute(
            "SELECT id,title,content,source_url,created_at,updated_at FROM knowledge ORDER BY updated_at DESC LIMIT ?",
            (MAX_SCAN,),
        ).fetchall()
    matches = []
    for row in rows:
        item = _decode(row)
        if item is None:
            continue
        haystack = _normalize(item["title"] + " " + item["content"])
        counts = [len(re.findall(r"\b" + re.escape(term) + r"\b", haystack)) for term in terms]
        coverage = sum(1 for count in counts if count)
        score = coverage * 10 + sum(counts)
        if score:
            item["score"] = score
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
            "SELECT id,title,content,source_url,created_at,updated_at FROM knowledge ORDER BY updated_at DESC LIMIT ?",
            (limite,),
        ).fetchall()
    return [item for row in rows if (item := _decode(row)) is not None]


def supprimer(identifiant: int) -> bool:
    try:
        identifiant = int(identifiant)
    except (TypeError, ValueError):
        return False
    with _db() as db:
        cursor = db.execute("DELETE FROM knowledge WHERE id=?", (identifiant,))
        return cursor.rowcount == 1


def health() -> dict:
    with _db() as db:
        count = db.execute("SELECT COUNT(*) FROM knowledge").fetchone()[0]
    return {"status": "ready", "count": count, "encryption": "AES-256-GCM"}
