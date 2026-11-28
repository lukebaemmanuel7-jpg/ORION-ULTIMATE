"""Historique conversationnel chiffré au repos, isolé par compte ORION."""
from __future__ import annotations
import os
import sqlite3
import binascii
from cryptography.exceptions import InvalidTag
from datetime import datetime, timezone
from modules.paths import DATA_ROOT
from modules.security_gateway.gateway import encrypt_text, decrypt_text

DB_DIR = DATA_ROOT / "conversations"
DB_PATH = DB_DIR / "history.sqlite3"
MAX_PER_USER = 200

def _connect():
    DB_DIR.mkdir(parents=True, exist_ok=True, mode=0o700)
    try: os.chmod(DB_DIR, 0o700)
    except OSError: pass
    db=sqlite3.connect(DB_PATH,timeout=15)
    db.row_factory=sqlite3.Row
    db.execute("PRAGMA busy_timeout=15000")
    db.execute("""CREATE TABLE IF NOT EXISTS messages (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        username TEXT NOT NULL,
        role TEXT NOT NULL CHECK(role IN ('user','assistant')),
        content TEXT NOT NULL,
        created_at TEXT NOT NULL
    )""")
    db.execute("CREATE INDEX IF NOT EXISTS idx_history_user_id ON messages(username,id)")
    try: os.chmod(DB_PATH,0o600)
    except OSError: pass
    return db

def enregistrer(username: str, messages: list[dict]) -> None:
    if not isinstance(username,str) or not username or len(username)>64:
        raise ValueError("Compte invalide.")
    now=datetime.now(timezone.utc).isoformat()
    db=_connect()
    try:
        for item in messages:
            role=item.get("role")
            content=item.get("content")
            if role not in {"user","assistant"} or not isinstance(content,str):
                continue
            content=content[:4000]
            encrypted=encrypt_text(content,b"orion-chat-history-v1")
            db.execute("INSERT INTO messages(username,role,content,created_at) VALUES(?,?,?,?)",
                       (username,role,encrypted,now))
        db.execute("""DELETE FROM messages WHERE username=? AND id NOT IN
            (SELECT id FROM messages WHERE username=? ORDER BY id DESC LIMIT ?)""",
            (username,username,MAX_PER_USER))
        db.commit()
    except Exception:
        db.rollback()
        raise
    finally: db.close()

def historique(username: str, limit: int=100) -> list[dict]:
    if not isinstance(username,str) or not username:
        return []
    try: limit=max(1,min(int(limit),MAX_PER_USER))
    except (TypeError,ValueError): limit=100
    db=_connect()
    try:
        rows=db.execute("SELECT role,content,created_at FROM messages WHERE username=? ORDER BY id DESC LIMIT ?",
                        (username,limit)).fetchall()
    finally: db.close()
    output=[]
    for row in reversed(rows):
        try:
            content=decrypt_text(row["content"],b"orion-chat-history-v1")
        except (InvalidTag, ValueError, UnicodeDecodeError, binascii.Error):
            continue
        output.append({"role":row["role"],"content":content,"created_at":row["created_at"]})
    return output

def effacer(username: str) -> int:
    if not isinstance(username,str) or not username:
        return 0
    db=_connect()
    try:
        cursor=db.execute("DELETE FROM messages WHERE username=?",(username,))
        db.commit()
        return cursor.rowcount
    finally: db.close()
