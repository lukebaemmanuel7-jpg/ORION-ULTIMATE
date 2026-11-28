"""ORION 2.8 security: password hashing, signed sessions and authenticated encryption."""
from __future__ import annotations
import base64, hashlib, hmac, json, os, secrets, sqlite3, time, threading
from pathlib import Path
from contextlib import contextmanager
from typing import Optional
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from modules.paths import SECURITY_DIR

VERSION = "2.8.0"
ROOT = Path(__file__).resolve().parents[2]
DATA_DIR = SECURITY_DIR
DB_PATH = Path(os.environ.get("ORION_AUTH_DB", DATA_DIR / "users.sqlite3"))
TOKEN_TTL = int(os.environ.get("ORION_TOKEN_TTL", "3600"))
_KEY_LOCK = threading.Lock()
SCRYPT_N, SCRYPT_R, SCRYPT_P = 2**14, 8, 1


@contextmanager
def _db():
    """Yield a short-lived SQLite connection and always close it."""
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    try:
        os.chmod(DB_PATH.parent, 0o700)
    except OSError:
        pass
    conn = sqlite3.connect(DB_PATH, timeout=10)
    conn.row_factory = sqlite3.Row
    try:
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("PRAGMA busy_timeout=10000")
        conn.execute("CREATE TABLE IF NOT EXISTS users (username TEXT PRIMARY KEY, salt BLOB NOT NULL, password_hash BLOB NOT NULL, created_at INTEGER NOT NULL, disabled INTEGER NOT NULL DEFAULT 0)")
        conn.execute("CREATE TABLE IF NOT EXISTS revoked_tokens (jti TEXT PRIMARY KEY, expires_at INTEGER NOT NULL)")
        try:
            os.chmod(DB_PATH, 0o600)
        except OSError:
            pass
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def _password_hash(password: str, salt: bytes) -> bytes:
    if not isinstance(password, str) or len(password) < 12 or len(password) > 1024:
        raise ValueError("Le mot de passe doit contenir entre 12 et 1024 caractères.")
    return hashlib.scrypt(password.encode("utf-8"), salt=salt, n=SCRYPT_N, r=SCRYPT_R, p=SCRYPT_P, dklen=32)


def create_user(username: str, password: str) -> None:
    if not isinstance(username, str) or not username.strip() or len(username) > 64:
        raise ValueError("Nom d'utilisateur invalide.")
    salt = secrets.token_bytes(16)
    digest = _password_hash(password, salt)
    with _db() as db:
        db.execute("INSERT INTO users(username,salt,password_hash,created_at) VALUES(?,?,?,?)", (username.strip(), salt, digest, int(time.time())))


def update_user_password(username: str, password: str) -> bool:
    """Replace an existing user's password without touching sessions, memory or keys."""
    if not isinstance(username, str) or not username.strip() or len(username) > 64:
        raise ValueError("Nom d'utilisateur invalide.")
    salt = secrets.token_bytes(16)
    digest = _password_hash(password, salt)
    with _db() as db:
        cur = db.execute(
            "UPDATE users SET salt=?, password_hash=?, disabled=0 WHERE username=?",
            (salt, digest, username.strip())
        )
        return cur.rowcount == 1


def ensure_bootstrap_user() -> bool:
    """Create initial admin only when env password supplied; never invent a default password."""
    password = os.environ.get("ORION_ADMIN_PASSWORD")
    with _db() as db:
        exists = db.execute("SELECT 1 FROM users LIMIT 1").fetchone()
    if not exists and password:
        create_user(os.environ.get("ORION_ADMIN_USER", "admin"), password)
        return True
    return False


def authenticate(username: str, password: str) -> bool:
    with _db() as db:
        row = db.execute("SELECT salt,password_hash,disabled FROM users WHERE username=?", (username,)).fetchone()
    if not row:
        # Constant-cost path to reduce username enumeration timing differences.
        _password_hash(password if isinstance(password, str) and len(password) >= 12 else "x"*12, b"\0"*16)
        return False
    if row[2]: return False
    try: candidate = _password_hash(password, row[0])
    except ValueError: return False
    return hmac.compare_digest(candidate, row[1])


def _ensure_private_data_dir() -> None:
    DATA_DIR.mkdir(parents=True, exist_ok=True, mode=0o700)
    try:
        os.chmod(DATA_DIR, 0o700)
    except OSError:
        pass


def _create_key_file(path: Path, key: bytes) -> None:
    """Create a private key once, tolerating simultaneous first requests."""
    try:
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    except FileExistsError:
        return
    with os.fdopen(fd, "wb") as stream:
        stream.write(key)
        stream.flush()
        os.fsync(stream.fileno())


def _signing_key() -> bytes:
    raw = os.environ.get("ORION_TOKEN_SECRET")
    if raw:
        key = raw.encode("utf-8")
        if len(key) < 32: raise RuntimeError("ORION_TOKEN_SECRET doit contenir au moins 32 octets.")
        return key
    with _KEY_LOCK:
        _ensure_private_data_dir()
        path = DATA_DIR / "token_secret.key"
        _create_key_file(path, secrets.token_bytes(48))
        try: os.chmod(path, 0o600)
        except OSError: pass
        key = path.read_bytes()
        if len(key) < 32:
            raise RuntimeError("Clé de signature locale invalide.")
        return key


def issue_token(username: str, ttl: int = TOKEN_TTL) -> str:
    now = int(time.time()); ttl = max(60, min(int(ttl), 86400))
    payload = {"sub": username, "iat": now, "exp": now + ttl, "jti": secrets.token_urlsafe(18)}
    body = base64.urlsafe_b64encode(json.dumps(payload, separators=(",", ":")).encode()).rstrip(b"=")
    sig = hmac.new(_signing_key(), body, hashlib.sha256).digest()
    return body.decode() + "." + base64.urlsafe_b64encode(sig).rstrip(b"=").decode()


def verify_token(token: str) -> Optional[dict]:
    try:
        body_s, sig_s = token.split(".", 1); body = body_s.encode()
        sig = base64.urlsafe_b64decode(sig_s + "=" * (-len(sig_s) % 4))
        expected = hmac.new(_signing_key(), body, hashlib.sha256).digest()
        if not hmac.compare_digest(sig, expected): return None
        payload = json.loads(base64.urlsafe_b64decode(body_s + "=" * (-len(body_s) % 4)))
        now = int(time.time())
        if not isinstance(payload, dict) or not payload.get("sub") or int(payload.get("exp", 0)) <= now: return None
        with _db() as db:
            if db.execute("SELECT 1 FROM revoked_tokens WHERE jti=? AND expires_at>?", (payload.get("jti", ""), now)).fetchone(): return None
        return payload
    except (ValueError, TypeError, KeyError, json.JSONDecodeError, RuntimeError):
        return None


def revoke_token(payload: dict) -> None:
    if payload and payload.get("jti"):
        with _db() as db:
            db.execute("INSERT OR REPLACE INTO revoked_tokens(jti,expires_at) VALUES(?,?)", (payload["jti"], int(payload.get("exp", time.time()))))
            db.execute("DELETE FROM revoked_tokens WHERE expires_at<=?", (int(time.time()),))


def _data_key() -> bytes:
    encoded = os.environ.get("ORION_DATA_KEY")
    if encoded:
        try: key = base64.urlsafe_b64decode(encoded + "=" * (-len(encoded) % 4))
        except Exception as exc: raise RuntimeError("ORION_DATA_KEY invalide (base64url attendu).") from exc
        if len(key) != 32: raise RuntimeError("ORION_DATA_KEY doit décoder exactement 32 octets.")
        return key
    with _KEY_LOCK:
        _ensure_private_data_dir()
        path = DATA_DIR / "data_encryption.key"
        _create_key_file(path, AESGCM.generate_key(bit_length=256))
        try: os.chmod(path, 0o600)
        except OSError: pass
        key = path.read_bytes()
        if len(key) != 32: raise RuntimeError("Clé de chiffrement locale invalide.")
        return key


def encrypt_text(plaintext: str, associated_data: bytes = b"orion-v2.8") -> str:
    if not isinstance(plaintext, str): raise TypeError("Le texte à chiffrer doit être une chaîne.")
    nonce = secrets.token_bytes(12)
    ciphertext = AESGCM(_data_key()).encrypt(nonce, plaintext.encode("utf-8"), associated_data)
    return "ORION2.8:" + base64.urlsafe_b64encode(nonce + ciphertext).decode().rstrip("=")


def decrypt_text(envelope: str, associated_data: bytes = b"orion-v2.8") -> str:
    if not isinstance(envelope, str) or not envelope.startswith("ORION2.8:"): raise ValueError("Format chiffré inconnu.")
    raw = base64.urlsafe_b64decode(envelope.split(":", 1)[1] + "=" * (-len(envelope.split(":", 1)[1]) % 4))
    if len(raw) < 12 + 16: raise ValueError("Enveloppe chiffrée tronquée.")
    return AESGCM(_data_key()).decrypt(raw[:12], raw[12:], associated_data).decode("utf-8")


def health() -> dict:
    with _db() as db: users = db.execute("SELECT COUNT(*) FROM users").fetchone()[0]
    return {"version": VERSION, "authentication": "ready" if users else "bootstrap_required", "users": users, "encryption": "AES-256-GCM", "password_kdf": "scrypt", "sessions": "HMAC-SHA256"}
