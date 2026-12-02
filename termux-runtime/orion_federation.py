"""Device identity, pinned peer trust and replay protection for ORION sync."""
from __future__ import annotations
import re
from dataclasses import dataclass
from threading import RLock

@dataclass(frozen=True)
class FederatedDevice:
    device_id: str
    display_name: str
    signing_public_key: bytes
    signing_key_id: str = "default"
    agreement_public_key: bytes = b""

    def valid(self) -> bool:
        return (
            isinstance(self.device_id, str) and re.fullmatch(r"[A-Za-z0-9_.-]{1,128}", self.device_id) is not None
            and isinstance(self.display_name, str) and 1 <= len(self.display_name) <= 120
            and isinstance(self.signing_key_id, str) and re.fullmatch(r"[A-Za-z0-9_.-]{1,128}", self.signing_key_id) is not None
            and isinstance(self.signing_public_key, bytes) and 16 <= len(self.signing_public_key) <= 4096
            and isinstance(self.agreement_public_key, bytes) and (not self.agreement_public_key or 16 <= len(self.agreement_public_key) <= 4096)
        )

class PeerTrustStore:
    """In-memory pin store. Production adapters must persist pins securely."""
    def __init__(self):
        self._peers = {}
        self._lock = RLock()

    def trust(self, device: FederatedDevice) -> None:
        if not isinstance(device, FederatedDevice) or not device.valid():
            raise ValueError("Identité d'appareil invalide.")
        with self._lock:
            self._peers[(device.device_id, device.signing_key_id)] = device

    def revoke(self, device_id: str, key_id: str) -> bool:
        with self._lock:
            return self._peers.pop((device_id, key_id), None) is not None

    def is_trusted(self, device_id: str, key_id: str) -> bool:
        with self._lock:
            return (device_id, key_id) in self._peers

    def get_trusted_device(self, device_id: str, key_id: str):
        with self._lock:
            return self._peers.get((device_id, key_id))

class ReplayGuard:
    """Rejects duplicate or stale sequence numbers per peer and session."""
    def __init__(self):
        self._highest = {}
        self._lock = RLock()

    def accept(self, device_id: str, session_id: str, sequence: int) -> bool:
        if not device_id or not session_id or type(sequence) is not int or sequence < 0:
            return False
        key = (device_id, session_id)
        with self._lock:
            previous = self._highest.get(key, -1)
            if sequence <= previous:
                return False
            self._highest[key] = sequence
            return True


class SQLitePeerTrustStore(PeerTrustStore):
    """Durable public-key pin store. Adding a peer is always an explicit action."""
    def __init__(self, path):
        import sqlite3
        from pathlib import Path
        trust_path = Path(path)
        trust_path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = RLock()
        self._db = sqlite3.connect(str(trust_path), check_same_thread=False)
        self._db.execute("""CREATE TABLE IF NOT EXISTS trusted_peers(
            device_id TEXT NOT NULL, key_id TEXT NOT NULL, display_name TEXT NOT NULL,
            public_key BLOB NOT NULL, agreement_public_key BLOB NOT NULL DEFAULT X'', PRIMARY KEY(device_id,key_id))""")
        columns = {row[1] for row in self._db.execute("PRAGMA table_info(trusted_peers)")}
        if "agreement_public_key" not in columns:
            self._db.execute("ALTER TABLE trusted_peers ADD COLUMN agreement_public_key BLOB NOT NULL DEFAULT X''")
        self._db.commit()

    def trust(self, device: FederatedDevice) -> None:
        if not isinstance(device, FederatedDevice) or not device.valid():
            raise ValueError("Identité d'appareil invalide.")
        with self._lock:
            self._db.execute(
                "INSERT OR REPLACE INTO trusted_peers(device_id,key_id,display_name,public_key,agreement_public_key) VALUES(?,?,?,?,?)",
                (device.device_id, device.signing_key_id, device.display_name, device.signing_public_key, device.agreement_public_key)
            )
            self._db.commit()

    def get_trusted_device(self, device_id: str, key_id: str):
        with self._lock:
            row = self._db.execute(
                "SELECT display_name,public_key,agreement_public_key FROM trusted_peers WHERE device_id=? AND key_id=?",
                (device_id, key_id)
            ).fetchone()
        return FederatedDevice(device_id, row[0], bytes(row[1]), key_id, bytes(row[2])) if row else None

    def is_trusted(self, device_id: str, key_id: str) -> bool:
        return self.get_trusted_device(device_id, key_id) is not None

    def revoke(self, device_id: str, key_id: str) -> bool:
        with self._lock:
            cursor = self._db.execute(
                "DELETE FROM trusted_peers WHERE device_id=? AND key_id=?", (device_id, key_id)
            )
            self._db.commit()
            return cursor.rowcount == 1

    def list_trusted_devices(self):
        with self._lock:
            rows = self._db.execute(
                "SELECT device_id,key_id,display_name,public_key,agreement_public_key FROM trusted_peers ORDER BY device_id,key_id"
            ).fetchall()
        return tuple(
            FederatedDevice(row[0], row[2], bytes(row[3]), row[1], bytes(row[4]))
            for row in rows
        )

    def close(self):
        with self._lock:
            self._db.close()


def public_key_fingerprint(device: FederatedDevice) -> str:
    import hashlib
    if not isinstance(device, FederatedDevice) or not device.valid():
        raise ValueError("Identité d'appareil invalide.")
    return hashlib.sha256(device.signing_public_key + device.agreement_public_key).hexdigest()


class SQLiteReplayGuard(ReplayGuard):
    """Durable anti-replay high-water marks, persisted transactionally."""
    def __init__(self, path, ttl_seconds: int = 2_592_000):
        import sqlite3
        from pathlib import Path
        if not 60 <= ttl_seconds <= 31_536_000:
            raise ValueError("Durée de conservation anti-rejeu hors limites.")
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        self.ttl_seconds = ttl_seconds
        self._lock = RLock()
        self._db = sqlite3.connect(str(target), check_same_thread=False, isolation_level=None)
        self._db.execute("""CREATE TABLE IF NOT EXISTS replay_state(
            device_id TEXT NOT NULL, session_id TEXT NOT NULL, highest_sequence INTEGER NOT NULL,
            updated_at INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(device_id,session_id))""")
        columns = {row[1] for row in self._db.execute("PRAGMA table_info(replay_state)")}
        if "updated_at" not in columns:
            import time
            self._db.execute("ALTER TABLE replay_state ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
            self._db.execute("UPDATE replay_state SET updated_at=?", (int(time.time()),))

    def accept(self, device_id: str, session_id: str, sequence: int) -> bool:
        import time
        if not device_id or not session_id or len(device_id) > 128 or len(session_id) > 128 or type(sequence) is not int or sequence < 0:
            return False
        now = int(time.time())
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                self._db.execute("DELETE FROM replay_state WHERE updated_at < ?", (now - self.ttl_seconds,))
                row = self._db.execute(
                    "SELECT highest_sequence FROM replay_state WHERE device_id=? AND session_id=?",
                    (device_id, session_id)
                ).fetchone()
                if row is not None and sequence <= row[0]:
                    self._db.execute("ROLLBACK")
                    return False
                self._db.execute(
                    "INSERT INTO replay_state(device_id,session_id,highest_sequence,updated_at) VALUES(?,?,?,?) "
                    "ON CONFLICT(device_id,session_id) DO UPDATE SET highest_sequence=excluded.highest_sequence,updated_at=excluded.updated_at",
                    (device_id, session_id, sequence, now)
                )
                self._db.execute("COMMIT")
                return True
            except Exception:
                if self._db.in_transaction:
                    self._db.execute("ROLLBACK")
                raise

    def close(self):
        with self._lock:
            self._db.close()


class SQLiteNonceGuard:
    """Persistent one-use nonce registry for authenticated outbox polling."""
    def __init__(self, path, ttl_seconds: int = 600):
        import sqlite3
        from pathlib import Path
        import time
        if not 60 <= ttl_seconds <= 86_400:
            raise ValueError("Durée de nonce hors limites.")
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        self.ttl_seconds = ttl_seconds
        self._lock = RLock()
        self._db = sqlite3.connect(str(target), check_same_thread=False, isolation_level=None)
        self._db.execute("""CREATE TABLE IF NOT EXISTS used_nonces(
            device_id TEXT NOT NULL, nonce TEXT NOT NULL, used_at INTEGER NOT NULL,
            PRIMARY KEY(device_id,nonce))""")

    def accept(self, device_id: str, nonce: str) -> bool:
        import time
        if not device_id or not nonce or len(nonce) > 128:
            return False
        now = int(time.time())
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                self._db.execute("DELETE FROM used_nonces WHERE used_at < ?", (now - self.ttl_seconds,))
                try:
                    self._db.execute("INSERT INTO used_nonces VALUES(?,?,?)", (device_id, nonce, now))
                except Exception:
                    self._db.execute("ROLLBACK")
                    return False
                self._db.execute("COMMIT")
                return True
            except Exception:
                if self._db.in_transaction:
                    self._db.execute("ROLLBACK")
                raise

    def close(self):
        with self._lock:
            self._db.close()
