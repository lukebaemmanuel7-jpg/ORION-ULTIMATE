"""Encrypted portable DATA adapter shared by Termux and desktop Python runtimes."""
from __future__ import annotations
import base64
import hashlib
import json
import os
import sqlite3
import time
import uuid
from pathlib import Path
from threading import RLock

from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from orion_sync_crypto import TermuxSyncIdentity, build_encrypted_sync_envelope

MAGIC = b"OPDATA1"
MAX_SNAPSHOT_BYTES = 700_000
MAX_ITEMS = 10_000
MAX_HISTORY = 200
MAX_FACTS = 10_000

class EncryptedPortableDataAdapter:
    """Reads/writes only portable ORION DATA categories; every file uses AES-GCM AAD."""
    def __init__(self, root, storage_key: bytes):
        if not isinstance(storage_key, bytes) or len(storage_key) != 32:
            raise ValueError("Clé DATA AES-256 obligatoire.")
        self.root = Path(root).expanduser()
        self.root.mkdir(parents=True, exist_ok=True)
        self.key = HKDF(algorithm=hashes.SHA256(), length=32, salt=None,
                        info=b"ORION-PORTABLE-DATA-v1").derive(storage_key)
        self._lock = RLock()
        ledger_path = self.root / "sync-ledger.sqlite"
        self.ledger = sqlite3.connect(str(ledger_path), isolation_level=None, check_same_thread=False)
        os.chmod(ledger_path, 0o600)
        self.ledger.execute("""CREATE TABLE IF NOT EXISTS applied_batches(
            peer_id TEXT NOT NULL, batch_id TEXT NOT NULL, applied_at INTEGER NOT NULL,
            PRIMARY KEY(peer_id,batch_id))""")

    def _path(self, relative: str) -> Path:
        path = (self.root / relative).resolve()
        if self.root.resolve() not in path.parents:
            raise ValueError("Chemin DATA interdit.")
        return path

    def _read(self, relative: str) -> bytes:
        path = self._path(relative)
        if not path.exists():
            return b""
        raw = path.read_bytes()
        if len(raw) < len(MAGIC) + 12 + 16 or not raw.startswith(MAGIC):
            raise ValueError("Fichier DATA chiffré invalide : " + relative)
        nonce = raw[len(MAGIC):len(MAGIC)+12]
        return AESGCM(self.key).decrypt(nonce, raw[len(MAGIC)+12:], ("ORION-DATA:" + relative).encode())

    def _seal(self, relative: str, clear: bytes) -> bytes:
        nonce = os.urandom(12)
        return MAGIC + nonce + AESGCM(self.key).encrypt(
            nonce, clear, ("ORION-DATA:" + relative).encode()
        )

    def _write_transaction(self, values: dict[str, bytes]) -> None:
        staged, backups = {}, {}
        try:
            for relative, clear in values.items():
                path = self._path(relative)
                path.parent.mkdir(parents=True, exist_ok=True)
                backups[path] = path.read_bytes() if path.exists() else None
                temp = path.with_name(path.name + "." + uuid.uuid4().hex + ".tmp")
                flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
                descriptor = os.open(temp, flags, 0o600)
                staged[path] = temp
                with os.fdopen(descriptor, "wb") as stream:
                    stream.write(self._seal(relative, clear))
                    stream.flush()
                    os.fsync(stream.fileno())
            for path, temp in staged.items():
                os.replace(temp, path)
                os.chmod(path, 0o600)
            for directory in {path.parent for path in staged}:
                try:
                    descriptor = os.open(directory, os.O_RDONLY)
                    try:
                        os.fsync(descriptor)
                    finally:
                        os.close(descriptor)
                except OSError:
                    pass
        except Exception:
            for path, previous in backups.items():
                try:
                    if previous is None:
                        path.unlink(missing_ok=True)
                    else:
                        path.write_bytes(previous)
                        os.chmod(path, 0o600)
                except Exception:
                    pass
            raise
        finally:
            for temp in staged.values():
                temp.unlink(missing_ok=True)

    @staticmethod
    def _decode_rows(raw: bytes):
        result = []
        for line in raw.decode("utf-8").splitlines():
            fields = line.split("\t")
            if len(fields) != 4:
                raise ValueError("Enregistrement portable DATA mal formé.")
            values = [
                base64.b64decode(x + "=" * (-len(x) % 4), altchars=b"-_", validate=True).decode("utf-8", errors="strict")
                for x in fields
            ]
            if not values[1] or not values[2]:
                raise ValueError("Titre ou contenu DATA absent.")
            result.append({"title": values[1], "content": values[2], "source": values[3] or None})
        return result

    @staticmethod
    def _encode_rows(items):
        lines = []
        for item in items:
            row = [str(uuid.uuid4()), item["title"], item["content"], item.get("source") or ""]
            lines.append("\t".join(
                base64.urlsafe_b64encode(value.encode("utf-8")).decode("ascii").rstrip("=")
                for value in row
            ))
        return ("\n".join(lines) + ("\n" if lines else "")).encode("utf-8")

    @staticmethod
    def _validate_facts(text: str) -> None:
        if not isinstance(text, str) or len(text.encode("utf-8")) > 500_000:
            raise ValueError("Journal de mémoire hors limites.")
        identifiers = set()
        lines = [line for line in text.splitlines() if line.strip()]
        if len(lines) > MAX_FACTS:
            raise ValueError("Trop de faits structurés.")
        for line in lines:
            fields = line.split(chr(9))
            if len(fields) != 9 or len(line) > 100_000:
                raise ValueError("Enregistrement de mémoire mal formé.")
            decoded = []
            for field in fields:
                raw = base64.b64decode(field + "=" * (-len(field) % 4), altchars=b"-_", validate=True)
                decoded.append(raw.decode("utf-8", errors="strict"))
            if not all(decoded[index] for index in range(6)):
                raise ValueError("Champs obligatoires de mémoire absents.")
            if decoded[0] in identifiers:
                raise ValueError("Identifiant de fait dupliqué.")
            identifiers.add(decoded[0])
            if int(decoded[6]) < 0 or not 0.0 <= float(decoded[7]) <= 1.0:
                raise ValueError("Métadonnées de fait invalides.")

    @staticmethod
    def _dedupe_facts(lines):
        result, seen = [], set()
        for line in lines:
            fields = line.split(chr(9))
            values = [
                base64.b64decode(fields[index] + "=" * (-len(fields[index]) % 4),
                                 altchars=b"-_", validate=True).decode("utf-8")
                for index in (1, 2, 3)
            ]
            key = tuple(value.strip().lower() for value in values)
            if key not in seen:
                seen.add(key)
                result.append(line)
        return result

    def snapshot_payload(self) -> bytes:
        facts = self._read("memory/facts.tsv").decode("utf-8")
        self._validate_facts(facts)
        memory = self._decode_rows(self._read("memory/memory.tsv"))
        knowledge = self._decode_rows(self._read("knowledge/knowledge.tsv"))
        if len(memory) > MAX_ITEMS or len(knowledge) > MAX_ITEMS:
            raise ValueError("Trop d'éléments DATA.")
        history = [
            base64.urlsafe_b64decode(line + "=" * (-len(line) % 4)).decode("utf-8")
            for line in self._read("conversations/history.tsv").decode("utf-8").splitlines()
            if line
        ][-MAX_HISTORY:]
        payload = json.dumps({
            "schema_version": 1,
            "memory_facts_tsv": facts,
            "portable_memory": memory[-MAX_ITEMS:],
            "knowledge": knowledge[-MAX_ITEMS:],
            "conversation_history": history,
        }, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        if len(payload) > MAX_SNAPSHOT_BYTES:
            raise ValueError("Snapshot DATA trop volumineux ; exporter par lots est nécessaire.")
        return payload

    def apply_incoming_batch(self, peer_id: str, batch_id: str, payload: bytes) -> bool:
        if not peer_id or not batch_id or not isinstance(payload, bytes) or len(payload) > MAX_SNAPSHOT_BYTES:
            return False
        with self._lock:
            row = self.ledger.execute(
                "SELECT 1 FROM applied_batches WHERE peer_id=? AND batch_id=?", (peer_id, batch_id)
            ).fetchone()
        if row:
            return True
        try:
            data = json.loads(payload.decode("utf-8"))
            if type(data.get("schema_version")) is not int or data.get("schema_version") != 1:
                return False
            facts = data.get("memory_facts_tsv", "")
            memory, knowledge, history = data.get("portable_memory", []), data.get("knowledge", []), data.get("conversation_history", [])
            self._validate_facts(facts)
            if not isinstance(memory, list) or not isinstance(knowledge, list) or not isinstance(history, list):
                return False
            if len(memory) > MAX_ITEMS or len(knowledge) > MAX_ITEMS or len(history) > MAX_HISTORY:
                return False
            for item in memory + knowledge:
                if not isinstance(item, dict) or not isinstance(item.get("title"), str) or not isinstance(item.get("content"), str):
                    return False
                if not item["title"] or not item["content"] or len(item["title"]) > 500 or len(item["content"]) > 20_000:
                    return False
                if item.get("source") is not None and (not isinstance(item["source"], str) or len(item["source"]) > 2_000):
                    return False
            if any(not isinstance(entry, str) or not entry or len(entry) > 2_000 for entry in history):
                return False

            existing_facts_text = self._read("memory/facts.tsv").decode("utf-8")
            self._validate_facts(existing_facts_text)
            existing_facts = existing_facts_text.splitlines()
            merged_facts = self._dedupe_facts(existing_facts + facts.splitlines())
            self._validate_facts(chr(10).join(merged_facts))
            existing_memory = self._decode_rows(self._read("memory/memory.tsv"))
            existing_knowledge = self._decode_rows(self._read("knowledge/knowledge.tsv"))
            merged_memory = self._merge_items(existing_memory, memory)
            merged_knowledge = self._merge_items(existing_knowledge, knowledge)
            existing_history = [
                base64.urlsafe_b64decode(line + "=" * (-len(line) % 4)).decode("utf-8")
                for line in self._read("conversations/history.tsv").decode("utf-8").splitlines() if line
            ]
            merged_history = list(dict.fromkeys(existing_history + history))[-MAX_HISTORY:]
            self._write_transaction({
                "memory/facts.tsv": ("\n".join(merged_facts) + ("\n" if merged_facts else "")).encode("utf-8"),
                "memory/memory.tsv": self._encode_rows(merged_memory[-MAX_ITEMS:]),
                "knowledge/knowledge.tsv": self._encode_rows(merged_knowledge[-MAX_ITEMS:]),
                "conversations/history.tsv": ("\n".join(
                    base64.urlsafe_b64encode(entry.encode("utf-8")).decode("ascii").rstrip("=")
                    for entry in merged_history
                ) + ("\n" if merged_history else "")).encode("utf-8"),
            })
            with self._lock:
                self.ledger.execute("INSERT OR IGNORE INTO applied_batches VALUES(?,?,?)",
                    (peer_id, batch_id, int(time.time() * 1000)))
            return True
        except Exception:
            return False

    @staticmethod
    def _merge_items(existing, incoming):
        result, seen = [], set()
        for item in existing + incoming:
            key = (item["title"].strip().lower(), item["content"].strip().lower(),
                   (item.get("source") or "").strip().lower())
            if key not in seen:
                seen.add(key)
                result.append(item)
        return result

    def enqueue_snapshot(self, identity: TermuxSyncIdentity, sender_device_id: str,
                         sender_display_name: str, sender_key_id: str, peer, outbox):
        payload = self.snapshot_payload()
        batch_id = "batch-" + hashlib.sha256(peer.device_id.encode("utf-8") + b"\\x00" + payload).hexdigest()
        wire = build_encrypted_sync_envelope(
            identity, sender_device_id, sender_display_name, sender_key_id,
            peer, batch_id, payload
        )
        outbox.enqueue(batch_id, peer.device_id, wire)
        return batch_id

    def close(self):
        with self._lock:
            self.ledger.close()
