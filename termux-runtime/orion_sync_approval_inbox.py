"""Encrypted, durable inbox for verified ORION sync messages awaiting approval.

Only opaque row IDs and key versions remain visible in SQLite. The complete
wire envelope and review state are AEAD-encrypted. This store never imports
memory records and never treats receipt as user approval.
"""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import re
import sqlite3
from threading import RLock
from typing import Callable

from orion_sync_protocol import VerifiedSyncMessage, MAX_WIRE_BYTES


class SQLiteSyncApprovalInbox:
    MAX_CAPACITY = 1024
    MAX_ENVELOPE_BYTES = MAX_WIRE_BYTES
    _ID = re.compile(r"[a-f0-9]{64}")
    _DEVICE = re.compile(r"[A-Za-z0-9._-]{8,80}")

    def __init__(self, database_path, *,
                 encrypt: Callable[[bytes, bytes], tuple[int, bytes]],
                 decrypt: Callable[[bytes, bytes, int], bytes],
                 capacity: int = 256):
        if not callable(encrypt) or not callable(decrypt):
            raise ValueError("Un fournisseur AEAD est obligatoire.")
        if type(capacity) is not int or not 1 <= capacity <= self.MAX_CAPACITY:
            raise ValueError("Capacité de la boîte d'approbation invalide.")
        self.path = Path(database_path).expanduser().absolute()
        cursor = self.path
        while cursor != cursor.parent:
            if cursor.is_symlink():
                raise ValueError("Chemin contenant un lien symbolique.")
            cursor = cursor.parent
        if self.path.exists() and not self.path.is_file():
            raise ValueError("Base de données non sûre.")
        self.path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        cursor = self.path
        while cursor != cursor.parent:
            if cursor.is_symlink():
                raise ValueError("Chemin contenant un lien symbolique.")
            cursor = cursor.parent
        self._encrypt, self._decrypt, self.capacity = encrypt, decrypt, capacity
        self._lock = RLock()
        self._db = sqlite3.connect(str(self.path), timeout=10,
                                   isolation_level=None, check_same_thread=False)
        try:
            os.chmod(self.path, 0o600)
            self._db.execute("PRAGMA journal_mode=WAL")
            self._db.execute("PRAGMA synchronous=FULL")
            self._db.execute("PRAGMA secure_delete=ON")
            self._db.execute("CREATE TABLE IF NOT EXISTS sync_approval_inbox ("
                             "message_id TEXT PRIMARY KEY NOT NULL, "
                             "key_version INTEGER NOT NULL, envelope_cipher BLOB NOT NULL)")
            if self.count() > capacity:
                raise ValueError("Boîte existante supérieure à la capacité.")
            # Fail closed: authenticate/decrypt every row before exposing store.
            for message_id, version, cipher in self._db.execute(
                    "SELECT message_id,key_version,envelope_cipher FROM sync_approval_inbox"):
                self._read_clear(message_id, version, cipher)
        except Exception:
            self._db.close()
            raise

    @staticmethod
    def _aad(message_id: str) -> bytes:
        return ("ORION-SYNC-APPROVAL-INBOX-V1\n" + message_id).encode("ascii")

    def _read_clear(self, message_id, version, cipher):
        if (not isinstance(message_id, str) or not self._ID.fullmatch(message_id)
                or type(version) is not int or version <= 0
                or not isinstance(cipher, bytes) or not cipher):
            raise ValueError("Ligne de boîte d'approbation corrompue.")
        raw = self._decrypt(cipher, self._aad(message_id), version)
        if not isinstance(raw, bytes) or not 1 <= len(raw) <= self.MAX_ENVELOPE_BYTES + 2048:
            raise ValueError("Enveloppe déchiffrée invalide.")
        data = json.loads(raw.decode("utf-8"))
        if (not isinstance(data, dict) or set(data) != {"wire_b64", "peer_id", "key_id", "received_at", "status"}
                or not isinstance(data["wire_b64"], str)
                or not isinstance(data["peer_id"], str) or not self._DEVICE.fullmatch(data["peer_id"])
                or not isinstance(data["key_id"], str) or not re.fullmatch(r"[A-Za-z0-9._-]{1,80}", data["key_id"])
                or type(data["received_at"]) is not int or data["received_at"] <= 0
                or data["status"] not in {"PENDING", "APPROVED", "REJECTED"}):
            raise ValueError("Contenu de boîte invalide.")
        import base64
        wire = base64.b64decode(data["wire_b64"], validate=True)
        if not 1 <= len(wire) <= self.MAX_ENVELOPE_BYTES:
            raise ValueError("Message réseau invalide.")
        return data, wire

    def stage_verified(self, raw_wire: bytes, message: VerifiedSyncMessage, *, received_at: int) -> str:
        """Persist only after caller has verified signature, trust and replay state."""
        import base64
        if (not isinstance(message, VerifiedSyncMessage) or not isinstance(raw_wire, bytes)
                or not 1 <= len(raw_wire) <= self.MAX_ENVELOPE_BYTES
                or type(received_at) is not int or received_at <= 0
                or message.sender.device_id == "" or message.recipient_device_id == ""):
            raise ValueError("Message vérifié ou horodatage invalide.")
        # Bind the persisted bytes to the verified object; do not let a caller
        # pair a valid VerifiedSyncMessage with a different unverified envelope.
        try:
            from orion_sync_protocol import _canonical, _unique_object
            envelope = json.loads(raw_wire.decode("utf-8"), object_pairs_hook=_unique_object)
            expected = {
                "format": "ORION-SYNC-WIRE", "version": 1,
                "sender_device_id": message.sender.device_id,
                "sender_key_id": message.sender.signing_key_id,
                "recipient_device_id": message.recipient_device_id,
                "session_id": message.session_id, "sequence": message.sequence,
                "payload_sha256": hashlib.sha256(message.payload).hexdigest(),
            }
            if (not isinstance(envelope, dict) or _canonical(envelope) != raw_wire
                    or any(envelope.get(k) != v for k, v in expected.items())
                    or base64.b64decode(envelope.get("payload_base64", ""), validate=True) != message.payload):
                raise ValueError("Wire différent du message vérifié.")
        except Exception as exc:
            raise ValueError("Impossible de lier le wire au message vérifié.") from exc
        message_id = hashlib.sha256(raw_wire).hexdigest()
        data = {"wire_b64": base64.b64encode(raw_wire).decode("ascii"),
                "peer_id": message.sender.device_id, "key_id": message.sender.signing_key_id,
                "received_at": received_at, "status": "PENDING"}
        clear = json.dumps(data, sort_keys=True, separators=(",", ":")).encode("utf-8")
        version, cipher = self._encrypt(clear, self._aad(message_id))
        if type(version) is not int or version <= 0 or not isinstance(cipher, bytes) or not cipher:
            raise ValueError("Échec du chiffrement de la boîte.")
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                row = self._db.execute("SELECT 1 FROM sync_approval_inbox WHERE message_id=?",
                                       (message_id,)).fetchone()
                if row:
                    self._db.execute("COMMIT")
                    return message_id
                count = self.count()
                if count >= self.capacity:
                    raise RuntimeError("Boîte d'approbation pleine.")
                self._db.execute("INSERT INTO sync_approval_inbox VALUES(?,?,?)",
                                 (message_id, version, cipher))
                self._db.execute("COMMIT")
            except Exception:
                self._db.execute("ROLLBACK")
                raise
        return message_id

    def list_pending(self) -> list[dict]:
        with self._lock:
            rows = self._db.execute(
                "SELECT message_id,key_version,envelope_cipher FROM sync_approval_inbox ORDER BY message_id"
            ).fetchall()
        result = []
        for mid, version, cipher in rows:
            data, _ = self._read_clear(mid, version, cipher)
            if data["status"] == "PENDING":
                result.append({"message_id": mid, "peer_id": data["peer_id"],
                               "key_id": data["key_id"], "received_at": data["received_at"]})
        return result

    def read_wire_for_review(self, message_id: str) -> bytes:
        with self._lock:
            row = self._db.execute(
                "SELECT key_version,envelope_cipher FROM sync_approval_inbox WHERE message_id=?",
                (message_id,)).fetchone()
        if row is None:
            raise KeyError("Message en attente introuvable.")
        data, wire = self._read_clear(message_id, row[0], row[1])
        if data["status"] != "PENDING":
            raise PermissionError("Ce message n'est plus en attente.")
        return wire

    def decide(self, message_id: str, *, decision: str) -> bool:
        if not isinstance(message_id, str) or not self._ID.fullmatch(message_id) or decision not in {"APPROVED", "REJECTED"}:
            return False
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                row = self._db.execute(
                    "SELECT key_version,envelope_cipher FROM sync_approval_inbox WHERE message_id=?",
                    (message_id,)).fetchone()
                if row is None:
                    self._db.execute("ROLLBACK")
                    return False
                data, _ = self._read_clear(message_id, row[0], row[1])
                if data["status"] != "PENDING":
                    self._db.execute("ROLLBACK")
                    return False
                data["status"] = decision
                clear = json.dumps(data, sort_keys=True, separators=(",", ":")).encode("utf-8")
                version, cipher = self._encrypt(clear, self._aad(message_id))
                if type(version) is not int or version <= 0 or not isinstance(cipher, bytes) or not cipher:
                    raise ValueError("Échec du chiffrement.")
                self._db.execute("UPDATE sync_approval_inbox SET key_version=?,envelope_cipher=? WHERE message_id=?",
                                 (version, cipher, message_id))
                self._db.execute("COMMIT")
                return True
            except Exception:
                self._db.execute("ROLLBACK")
                raise

    def count(self) -> int:
        return int(self._db.execute("SELECT COUNT(*) FROM sync_approval_inbox").fetchone()[0])

    def close(self):
        with self._lock:
            self._db.close()
