"""Authenticated, versioned device trust registry for ORION.

The registry never creates or exports private keys. Its integrity key must be
provided by a platform key provider (Android Keystore bridge, Termux secret
store, or PC OS credential store). A missing/weak key fails closed.
Enrollment requires BOTH an explicit administrator approval signature and a
proof-of-possession signature from the device being enrolled.
"""
from __future__ import annotations

import hashlib
import hmac
import json
import re
import secrets
import sqlite3
import threading
import time
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

from orion_federation import FederatedDevice

REGISTRY_SCHEMA_VERSION = 1
CHALLENGE_TTL_SECONDS = 300
MAX_AUTHORIZATION_TTL_SECONDS = 60 * 60 * 24 * 365
DEFAULT_AUTHORIZATION_TTL_SECONDS = 60 * 60 * 24 * 90
ALLOWED_SYNC_PERMISSIONS = frozenset({"sync:read", "sync:write"})
ALLOWED_SYNC_DOMAINS = frozenset({"KNOWLEDGE", "DOCUMENT", "TASK"})


def _is_canonical_uuid(value: str) -> bool:
    try:
        return str(uuid.UUID(value)) == value
    except (ValueError, AttributeError, TypeError):
        return False


def _canonical(value: dict) -> bytes:
    return json.dumps(value, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":"), allow_nan=False).encode("utf-8")


def _key(provider: Callable[[], bytes]) -> bytes:
    if not callable(provider):
        raise TypeError("Un fournisseur de clé d'intégrité est obligatoire.")
    value = provider()
    if not isinstance(value, bytes) or len(value) < 32:
        raise RuntimeError("Clé d'intégrité indisponible ou trop faible.")
    return value


@dataclass(frozen=True)
class EnrollmentChallenge:
    challenge_id: str
    device_id: str
    nonce: bytes
    expires_at: int
    registry_version: int
    permissions: tuple[str, ...] = ("sync:read", "sync:write")
    allowed_domains: tuple[str, ...] = ()
    authorization_ttl_seconds: int = DEFAULT_AUTHORIZATION_TTL_SECONDS

    def signed_payload(self) -> bytes:
        return _canonical({
            "purpose": "orion-device-enrollment-v1",
            "challenge_id": self.challenge_id,
            "device_id": self.device_id,
            "nonce": self.nonce.hex(),
            "expires_at": self.expires_at,
            "registry_version": self.registry_version,
            "permissions": list(self.permissions),
            "allowed_domains": list(self.allowed_domains),
            "authorization_ttl_seconds": self.authorization_ttl_seconds,
        })


@dataclass(frozen=True)
class TrustRecord:
    device: FederatedDevice
    state: str
    permissions: tuple[str, ...]
    allowed_domains: tuple[str, ...]
    created_at: int
    expires_at: int
    version: int


class OrionAuthenticatedTrustRegistry:
    """SQLite registry with per-record MACs, chained audit events and CAS.

    verify_device_proof(device, challenge_payload, proof) validates possession
    of the candidate's private signing key.
    verify_admin_approval(challenge_payload, approval) validates a signature
    made by an already-authorized local administrator.
    """

    def __init__(self, database_path: str | Path, *,
                 integrity_key_provider: Callable[[], bytes],
                 verify_device_proof: Callable[[FederatedDevice, bytes, bytes], bool],
                 verify_admin_approval: Callable[[bytes, bytes], bool]):
        self.path = Path(database_path)
        self.path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        self._key_provider = integrity_key_provider
        self._verify_proof = verify_device_proof
        self._verify_approval = verify_admin_approval
        if not callable(verify_device_proof) or not callable(verify_admin_approval):
            raise TypeError("Vérificateurs de preuve et d'approbation obligatoires.")
        # Check key availability at startup; never silently downgrade.
        _key(self._key_provider)
        self._lock = threading.RLock()
        self._challenges: dict[str, EnrollmentChallenge] = {}
        self._db = sqlite3.connect(
            str(self.path),
            check_same_thread=False,
            isolation_level=None,
        )
        try:
            self._db.execute("PRAGMA journal_mode=WAL")
            self._db.execute("PRAGMA synchronous=FULL")
            self._db.execute("PRAGMA foreign_keys=ON")
            self._db.execute("""CREATE TABLE IF NOT EXISTS registry_meta (
                id INTEGER PRIMARY KEY CHECK(id=1),
                schema_version INTEGER NOT NULL,
                registry_version INTEGER NOT NULL,
                last_event_hash TEXT NOT NULL,
                mac TEXT NOT NULL
            )""")
            self._db.execute("""CREATE TABLE IF NOT EXISTS trusted_devices (
                device_id TEXT NOT NULL,
                key_id TEXT NOT NULL,
                name TEXT NOT NULL,
                public_key BLOB NOT NULL,
                protocol_version INTEGER NOT NULL DEFAULT 1,
                key_agreement_public_key BLOB NOT NULL DEFAULT X'',
                state TEXT NOT NULL,
                permissions_json TEXT NOT NULL,
                allowed_domains_json TEXT NOT NULL DEFAULT '[]',
                created_at INTEGER NOT NULL,
                expires_at INTEGER NOT NULL,
                record_version INTEGER NOT NULL,
                mac TEXT NOT NULL,
                PRIMARY KEY(device_id, key_id)
            )""")
            self._db.execute("""CREATE TABLE IF NOT EXISTS trust_events (
                event_version INTEGER PRIMARY KEY,
                event_type TEXT NOT NULL,
                device_id TEXT NOT NULL,
                key_id TEXT NOT NULL,
                occurred_at INTEGER NOT NULL,
                details_json TEXT NOT NULL,
                previous_hash TEXT NOT NULL,
                event_hash TEXT NOT NULL,
                mac TEXT NOT NULL
            )""")
            self._migrate_device_key_columns()
            self._db.execute("CREATE INDEX IF NOT EXISTS trust_state_idx ON trusted_devices(state, expires_at)")
            self._initialize_meta()
        except BaseException:
            self._db.close()
            raise

    def _migrate_device_key_columns(self) -> None:
        self._db.execute("BEGIN IMMEDIATE")
        try:
            columns = {row[1] for row in self._db.execute("PRAGMA table_info(trusted_devices)")}
            has_protocol = "protocol_version" in columns
            has_agreement = "key_agreement_public_key" in columns
            has_domains = "allowed_domains_json" in columns
            if has_protocol != has_agreement or (has_domains and not has_protocol):
                raise RuntimeError("Schéma partiel du registre de confiance; migration refusée.")
            added = False
            if not has_protocol:
                self._db.execute(
                    "ALTER TABLE trusted_devices ADD COLUMN protocol_version INTEGER NOT NULL DEFAULT 1"
                )
                self._db.execute(
                    "ALTER TABLE trusted_devices ADD COLUMN key_agreement_public_key BLOB NOT NULL DEFAULT X''"
                )
                added = True
            if not has_domains:
                self._db.execute(
                    "ALTER TABLE trusted_devices ADD COLUMN allowed_domains_json TEXT NOT NULL DEFAULT '[]'"
                )
                added = True
            if added:
                if not has_protocol:
                    rows = self._db.execute("""SELECT device_id,key_id,name,public_key,state,
                        permissions_json,created_at,expires_at,record_version,mac
                        FROM trusted_devices""").fetchall()
                else:
                    rows = self._db.execute("""SELECT device_id,key_id,name,public_key,
                        protocol_version,key_agreement_public_key,state,permissions_json,
                        created_at,expires_at,record_version,mac FROM trusted_devices""").fetchall()
                for row in rows:
                    if not has_protocol:
                        (device_id, key_id, name, public_key, state, permissions_json,
                         created, expires, version, old_mac) = row
                        legacy = {
                            "device_id": device_id, "key_id": key_id, "name": name,
                            "public_key": bytes(public_key).hex(), "state": state,
                            "permissions": json.loads(permissions_json), "created_at": created,
                            "expires_at": expires, "record_version": version,
                        }
                        if not hmac.compare_digest(old_mac, self._mac(_canonical(legacy))):
                            raise RuntimeError("Enregistrement legacy v1 altéré; migration refusée.")
                        migrated = dict(legacy)
                        migrated["protocol_version"] = 1
                        migrated["key_agreement_public_key"] = ""
                        migrated["allowed_domains"] = []
                        device = FederatedDevice(device_id, name, bytes(public_key))
                    else:
                        (device_id, key_id, name, public_key, protocol_version,
                         agreement_key, state, permissions_json, created, expires,
                         version, old_mac) = row
                        intermediate = {
                            "device_id": device_id, "key_id": key_id, "name": name,
                            "public_key": bytes(public_key).hex(),
                            "protocol_version": protocol_version,
                            "key_agreement_public_key": bytes(agreement_key).hex(),
                            "state": state, "permissions": json.loads(permissions_json),
                            "created_at": created, "expires_at": expires,
                            "record_version": version,
                        }
                        if not hmac.compare_digest(old_mac, self._mac(_canonical(intermediate))):
                            raise RuntimeError("Enregistrement v2 intermédiaire altéré; migration refusée.")
                        migrated = dict(intermediate)
                        migrated["allowed_domains"] = []
                        device = FederatedDevice(
                            device_id, name, bytes(public_key), protocol_version, bytes(agreement_key)
                        )
                    if not device.valid() or device.signing_key_id != key_id:
                        raise RuntimeError("Identité legacy invalide; migration refusée.")
                    self._db.execute(
                        "UPDATE trusted_devices SET mac=? WHERE device_id=? AND key_id=?",
                        (self._mac(_canonical(migrated)), device_id, key_id),
                    )
            self._db.execute("COMMIT")
        except Exception:
            self._db.execute("ROLLBACK")
            raise

    def _mac(self, payload: bytes) -> str:
        return hmac.new(_key(self._key_provider), payload, hashlib.sha256).hexdigest()

    def _initialize_meta(self) -> None:
        with self._lock:
            row = self._db.execute("SELECT schema_version, registry_version, last_event_hash, mac FROM registry_meta WHERE id=1").fetchone()
            if row is None:
                payload = _canonical({"schema_version": REGISTRY_SCHEMA_VERSION,
                                      "registry_version": 0, "last_event_hash": ""})
                self._db.execute("INSERT INTO registry_meta VALUES (1, ?, 0, '', ?)",
                                 (REGISTRY_SCHEMA_VERSION, self._mac(payload)))
            else:
                self._verify_meta(row)

    def _verify_meta(self, row) -> None:
        schema, version, last_hash, mac = row
        payload = _canonical({"schema_version": schema, "registry_version": version,
                              "last_event_hash": last_hash})
        if schema != REGISTRY_SCHEMA_VERSION or not hmac.compare_digest(mac, self._mac(payload)):
            raise RuntimeError("Registre de confiance corrompu ou version incompatible.")

    def _meta(self):
        row = self._db.execute("SELECT schema_version, registry_version, last_event_hash, mac FROM registry_meta WHERE id=1").fetchone()
        if row is None:
            raise RuntimeError("Métadonnées du registre absentes.")
        self._verify_meta(row)
        return row

    @property
    def version(self) -> int:
        with self._lock:
            return int(self._meta()[1])

    def create_enrollment_challenge(
        self, device_id: str, *,
        permissions: tuple[str, ...] = ("sync:read", "sync:write"),
        allowed_domains: tuple[str, ...] = (),
        authorization_ttl_seconds: int = DEFAULT_AUTHORIZATION_TTL_SECONDS,
        now_seconds: int | None = None,
    ) -> EnrollmentChallenge:
        if not isinstance(device_id, str) or not re.fullmatch(r"[A-Za-z0-9._-]{8,80}", device_id):
            raise ValueError("Identité candidate invalide.")
        if (not isinstance(permissions, tuple)
            or len(set(permissions)) != len(permissions)
            or not set(permissions).issubset(ALLOWED_SYNC_PERMISSIONS)):
            raise ValueError("Permissions de synchronisation invalides.")
        if (not isinstance(allowed_domains, tuple)
            or len(set(allowed_domains)) != len(allowed_domains)
            or not set(allowed_domains).issubset(ALLOWED_SYNC_DOMAINS)
            or (allowed_domains and not permissions)):
            raise ValueError("Domaines de synchronisation invalides.")
        if type(authorization_ttl_seconds) is not int or not 1 <= authorization_ttl_seconds <= MAX_AUTHORIZATION_TTL_SECONDS:
            raise ValueError("Durée d'autorisation hors limites.")
        now = int(time.time()) if now_seconds is None else now_seconds
        with self._lock:
            _, version, _, _ = self._meta()
            challenge = EnrollmentChallenge(
                secrets.token_hex(16), device_id, secrets.token_bytes(32),
                now + CHALLENGE_TTL_SECONDS, version,
                tuple(sorted(permissions)), tuple(sorted(allowed_domains)),
                authorization_ttl_seconds)
            self._challenges[challenge.challenge_id] = challenge
            return challenge

    def enroll(self, device: FederatedDevice, *, challenge_id: str,
               proof_of_possession: bytes, administrator_approval: bytes,
               permissions: tuple[str, ...] = ("sync:read", "sync:write"),
               allowed_domains: tuple[str, ...] = (),
               authorization_ttl_seconds: int = DEFAULT_AUTHORIZATION_TTL_SECONDS,
               expected_registry_version: int,
               now_seconds: int | None = None) -> TrustRecord:
        if not isinstance(device, FederatedDevice) or not device.valid():
            raise ValueError("Identité cryptographique invalide.")
        if not isinstance(proof_of_possession, bytes) or not proof_of_possession:
            raise PermissionError("Preuve de possession absente.")
        if not isinstance(administrator_approval, bytes) or not administrator_approval:
            raise PermissionError("Approbation explicite de l'administrateur absente.")
        if (not isinstance(permissions, tuple)
            or len(set(permissions)) != len(permissions)
            or not set(permissions).issubset(ALLOWED_SYNC_PERMISSIONS)):
            raise ValueError("Autorisations invalides.")
        if (not isinstance(allowed_domains, tuple)
            or len(set(allowed_domains)) != len(allowed_domains)
            or not set(allowed_domains).issubset(ALLOWED_SYNC_DOMAINS)
            or (allowed_domains and not permissions)):
            raise ValueError("Domaines autorisés invalides.")
        if type(authorization_ttl_seconds) is not int or not 1 <= authorization_ttl_seconds <= MAX_AUTHORIZATION_TTL_SECONDS:
            raise ValueError("Durée d'autorisation hors limites.")
        now = int(time.time()) if now_seconds is None else now_seconds
        with self._lock:
            challenge = self._challenges.pop(challenge_id, None)
            if challenge is None or challenge.device_id != device.device_id or challenge.expires_at < now:
                raise PermissionError("Défi d'enrôlement absent, expiré ou destiné à un autre appareil.")
            if challenge.registry_version != expected_registry_version:
                raise RuntimeError("Conflit de version du registre; recommencer l'enrôlement.")
            if (tuple(sorted(permissions)) != challenge.permissions
                or tuple(sorted(allowed_domains)) != challenge.allowed_domains
                or authorization_ttl_seconds != challenge.authorization_ttl_seconds):
                raise PermissionError("Les permissions, domaines ou la durée ne correspondent pas à l'approbation signée.")
            signed_payload = challenge.signed_payload()
            if not self._verify_approval(signed_payload, administrator_approval):
                raise PermissionError("Approbation administrateur invalide.")
            if not self._verify_proof(device, signed_payload, proof_of_possession):
                raise PermissionError("Preuve de possession de la clé invalide.")
            self._db.execute("BEGIN IMMEDIATE")
            try:
                schema, current_version, previous_hash, _ = self._meta()
                if current_version != expected_registry_version:
                    raise RuntimeError("Conflit de mise à jour concurrente du registre.")
                key_id = device.signing_key_id
                expires = now + authorization_ttl_seconds
                next_version = current_version + 1
                record = {
                    "device_id": device.device_id, "key_id": key_id,
                    "name": device.display_name, "public_key": device.signing_public_key.hex(),
                    "protocol_version": device.protocol_version,
                    "key_agreement_public_key": device.key_agreement_public_key.hex(),
                    "state": "trusted", "permissions": sorted(set(permissions)),
                    "allowed_domains": sorted(set(allowed_domains)),
                    "created_at": now, "expires_at": expires,
                    "record_version": next_version,
                }
                record_mac = self._mac(_canonical(record))
                self._db.execute("""INSERT INTO trusted_devices
                    (device_id,key_id,name,public_key,protocol_version,key_agreement_public_key,
                     state,permissions_json,allowed_domains_json,created_at,expires_at,record_version,mac)
                    VALUES (?, ?, ?, ?, ?, ?, 'trusted', ?, ?, ?, ?, ?, ?)""",
                    (device.device_id, key_id, device.display_name, device.signing_public_key,
                     device.protocol_version, device.key_agreement_public_key,
                     json.dumps(record["permissions"], separators=(",", ":")),
                     json.dumps(record["allowed_domains"], separators=(",", ":")),
                     now, expires, next_version, record_mac))
                self._append_event(next_version, "enrolled", device.device_id,
                                   key_id, now, {"permissions": record["permissions"],
                                                 "allowed_domains": record["allowed_domains"],
                                                 "expires_at": expires}, previous_hash)
                self._write_meta(next_version, self._last_event_hash())
                self._db.commit()
                return TrustRecord(device, "trusted", tuple(record["permissions"]),
                                   tuple(record["allowed_domains"]), now, expires, next_version)
            except Exception:
                self._db.rollback()
                raise

    def _record_from_row(self, row) -> TrustRecord:
        (device_id, key_id, name, public_key, protocol_version, key_agreement_public_key,
         state, permissions_json, allowed_domains_json, created, expires, version, mac) = row
        device = FederatedDevice(
            device_id, name, bytes(public_key), protocol_version, bytes(key_agreement_public_key)
        )
        permissions = json.loads(permissions_json)
        allowed_domains = json.loads(allowed_domains_json)
        if (not isinstance(permissions, list) or len(set(permissions)) != len(permissions)
            or not set(permissions).issubset(ALLOWED_SYNC_PERMISSIONS)
            or not isinstance(allowed_domains, list) or len(set(allowed_domains)) != len(allowed_domains)
            or not set(allowed_domains).issubset(ALLOWED_SYNC_DOMAINS)
            or (allowed_domains and not permissions)):
            raise RuntimeError("Scopes de confiance invalides.")
        payload = _canonical({
            "device_id": device_id, "key_id": key_id, "name": name,
            "public_key": bytes(public_key).hex(),
            "protocol_version": protocol_version,
            "key_agreement_public_key": bytes(key_agreement_public_key).hex(),
            "state": state, "permissions": permissions, "allowed_domains": allowed_domains,
            "created_at": created, "expires_at": expires, "record_version": version,
        })
        if not device.valid() or device.signing_key_id != key_id or not hmac.compare_digest(mac, self._mac(payload)):
            raise RuntimeError("Enregistrement de confiance altéré.")
        return TrustRecord(device, state, tuple(permissions), tuple(allowed_domains), created, expires, version)

    def get_trusted_device(self, device_id: str, key_id: str) -> FederatedDevice | None:
        with self._lock:
            self._meta()
            row = self._db.execute("""SELECT device_id,key_id,name,public_key,protocol_version,key_agreement_public_key,state,
                permissions_json,allowed_domains_json,created_at,expires_at,record_version,mac
                FROM trusted_devices WHERE device_id=? AND key_id=?""",
                (device_id, key_id)).fetchone()
            if row is None:
                return None
            record = self._record_from_row(row)
            if record.state != "trusted" or record.expires_at <= int(time.time()):
                return None
            return record.device

    def get_trusted_device_by_id(self, device_id: str) -> FederatedDevice | None:
        """Resolve only an unambiguous, currently trusted identity by device ID."""
        if not isinstance(device_id, str) or not re.fullmatch(r"[A-Za-z0-9._-]{8,80}", device_id):
            return None
        with self._lock:
            self._meta()
            rows = self._db.execute("""SELECT device_id,key_id,name,public_key,protocol_version,key_agreement_public_key,state,
                permissions_json,allowed_domains_json,created_at,expires_at,record_version,mac
                FROM trusted_devices WHERE device_id=?""", (device_id,)).fetchall()
            records = []
            now = int(time.time())
            for row in rows:
                record = self._record_from_row(row)
                if record.state == "trusted" and record.expires_at > now:
                    records.append(record)
            if len(records) != 1:
                return None
            return records[0].device

    def is_trusted(self, device_id: str, key_id: str) -> bool:
        return self.get_trusted_device(device_id, key_id) is not None

    def authorize(self, device_id: str, key_id: str, permission: str,
                  *, domain: str | None = None, now_seconds: int | None = None) -> bool:
        now = int(time.time()) if now_seconds is None else now_seconds
        with self._lock:
            self._meta()
            row = self._db.execute("""SELECT device_id,key_id,name,public_key,protocol_version,key_agreement_public_key,state,
                permissions_json,allowed_domains_json,created_at,expires_at,record_version,mac
                FROM trusted_devices WHERE device_id=? AND key_id=?""",
                (device_id, key_id)).fetchone()
            if row is None:
                return False
            record = self._record_from_row(row)
            return (record.state == "trusted" and record.expires_at > now
                    and permission in record.permissions
                    and (domain is None or domain in record.allowed_domains))

    def revoke(self, device_id: str, key_id: str, *,
               expected_registry_version: int,
               now_seconds: int | None = None) -> bool:
        now = int(time.time()) if now_seconds is None else now_seconds
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                _, current, previous_hash, _ = self._meta()
                if current != expected_registry_version:
                    raise RuntimeError("Conflit de version du registre.")
                row = self._db.execute("""SELECT device_id,key_id,name,public_key,protocol_version,key_agreement_public_key,state,
                    permissions_json,allowed_domains_json,created_at,expires_at,record_version,mac
                    FROM trusted_devices WHERE device_id=? AND key_id=?""",
                    (device_id, key_id)).fetchone()
                if row is None:
                    self._db.rollback()
                    return False
                old = self._record_from_row(row)
                if old.state == "revoked":
                    self._db.rollback()
                    return False
                next_version = current + 1
                record = {
                    "device_id": device_id, "key_id": key_id, "name": old.device.display_name,
                    "public_key": old.device.signing_public_key.hex(),
                    "protocol_version": old.device.protocol_version,
                    "key_agreement_public_key": old.device.key_agreement_public_key.hex(),
                    "state": "revoked", "permissions": list(old.permissions),
                    "allowed_domains": list(old.allowed_domains), "created_at": old.created_at,
                    "expires_at": old.expires_at, "record_version": next_version,
                }
                self._db.execute("""UPDATE trusted_devices SET state='revoked',
                    record_version=?, mac=? WHERE device_id=? AND key_id=?""",
                    (next_version, self._mac(_canonical(record)), device_id, key_id))
                self._append_event(next_version, "revoked", device_id, key_id, now, {
                    "permissions": list(old.permissions),
                    "allowed_domains": list(old.allowed_domains),
                }, previous_hash)
                self._write_meta(next_version, self._last_event_hash())
                self._db.commit()
                return True
            except Exception:
                self._db.rollback()
                raise

    def apply_signed_revocation(
        self, *, issuer: FederatedDevice, target_device_id: str,
        target_key_id: str, event_id: str, registry_version: int,
        issued_at: int, signature: bytes,
        verify_issuer_authority: Callable[[FederatedDevice], bool],
        verify_signature: Callable[[FederatedDevice, bytes, bytes], bool],
        now_seconds: int | None = None,
    ) -> str:
        """Apply an authenticated federation revocation as one durable transaction.

        The caller must resolve issuer against an independently pinned authority
        registry. Sync permissions never imply revocation authority. The signed
        transcript is byte-for-byte compatible with ORION-FEDERATION-REVOCATION-V1.
        """
        if (not isinstance(issuer, FederatedDevice) or not issuer.valid()
            or not isinstance(target_device_id, str)
            or not re.fullmatch(r"[A-Za-z0-9._-]{8,80}", target_device_id)
            or not isinstance(target_key_id, str)
            or not re.fullmatch(r"[a-f0-9]{64}", target_key_id)
            or not isinstance(event_id, str)
            or not _is_canonical_uuid(event_id)
            or type(registry_version) is not int or registry_version <= 0
            or type(issued_at) is not int or issued_at <= 0
            or not isinstance(signature, bytes) or len(signature) != 64
            or (issuer.device_id == target_device_id and issuer.signing_key_id == target_key_id)
            or not callable(verify_issuer_authority) or not callable(verify_signature)
            or (now_seconds is not None and type(now_seconds) is not int)):
            raise ValueError("Événement de révocation fédérée invalide.")
        payload = "\n".join((
            "ORION-FEDERATION-REVOCATION-V1",
            issuer.device_id, issuer.signing_key_id,
            target_device_id, target_key_id, event_id,
            str(registry_version), str(issued_at),
        )).encode("utf-8")
        try:
            authorized = verify_issuer_authority(issuer)
        except Exception as exc:
            raise PermissionError("Vérification de l'autorité de révocation indisponible.") from exc
        if authorized is not True:
            raise PermissionError("Émetteur sans autorité de révocation indépendante.")
        try:
            valid_signature = verify_signature(issuer, payload, signature)
        except Exception as exc:
            raise PermissionError("Vérification de signature de révocation indisponible.") from exc
        if valid_signature is not True:
            raise PermissionError("Signature de révocation invalide.")
        now = int(time.time()) if now_seconds is None else now_seconds
        if now <= 0:
            raise ValueError("Horodatage local invalide.")
        if now < issued_at:
            raise PermissionError("Événement de révocation daté dans le futur.")
        event_fingerprint = hashlib.sha256(payload + signature).hexdigest()
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                _, current, previous_hash, _ = self._meta()
                # Event IDs are globally single-use. Only byte-identical signed
                # retransmissions are idempotent; ID reuse with changed content is rejected.
                rows = self._db.execute(
                    "SELECT details_json FROM trust_events WHERE event_type='revoked'"
                ).fetchall()
                for (details_json,) in rows:
                    details = json.loads(details_json)
                    if details.get("event_id") == event_id:
                        self._db.rollback()
                        return ("ALREADY_APPLIED" if hmac.compare_digest(
                            details.get("event_fingerprint", ""), event_fingerprint
                        ) else "REJECTED")
                if registry_version != current + 1:
                    self._db.rollback()
                    return "STALE_REGISTRY_VERSION"
                row = self._db.execute("""SELECT device_id,key_id,name,public_key,protocol_version,
                    key_agreement_public_key,state,permissions_json,allowed_domains_json,
                    created_at,expires_at,record_version,mac
                    FROM trusted_devices WHERE device_id=? AND key_id=?""",
                    (target_device_id, target_key_id)).fetchone()
                if row is None:
                    self._db.rollback()
                    return "NOT_FOUND"
                old = self._record_from_row(row)
                if old.state == "revoked":
                    self._db.rollback()
                    return "ALREADY_REVOKED"
                next_version = current + 1
                record = {
                    "device_id": target_device_id, "key_id": target_key_id,
                    "name": old.device.display_name, "public_key": old.device.signing_public_key.hex(),
                    "protocol_version": old.device.protocol_version,
                    "key_agreement_public_key": old.device.key_agreement_public_key.hex(),
                    "state": "revoked", "permissions": list(old.permissions),
                    "allowed_domains": list(old.allowed_domains),
                    "created_at": old.created_at, "expires_at": old.expires_at,
                    "record_version": next_version,
                }
                self._db.execute("""UPDATE trusted_devices SET state='revoked',
                    record_version=?, mac=? WHERE device_id=? AND key_id=?""",
                    (next_version, self._mac(_canonical(record)), target_device_id, target_key_id))
                self._append_event(next_version, "revoked", target_device_id, target_key_id,
                    now, {"event_id": event_id, "event_fingerprint": event_fingerprint,
                          "issuer_device_id": issuer.device_id,
                          "issuer_key_id": issuer.signing_key_id,
                          "issued_at": issued_at, "registry_version": registry_version,
                          "permissions": list(old.permissions),
                          "allowed_domains": list(old.allowed_domains)}, previous_hash)
                self._write_meta(next_version, self._last_event_hash())
                self._db.commit()
                return "APPLIED"
            except Exception:
                self._db.rollback()
                raise

    def _append_event(self, version: int, kind: str, device_id: str,
                      key_id: str, now: int, details: dict, previous_hash: str) -> None:
        event = {"version": version, "kind": kind, "device_id": device_id,
                 "key_id": key_id, "occurred_at": now, "details": details,
                 "previous_hash": previous_hash}
        digest = hashlib.sha256(_canonical(event)).hexdigest()
        mac = self._mac(_canonical({"event": event, "event_hash": digest}))
        self._db.execute("INSERT INTO trust_events VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                         (version, kind, device_id, key_id, now,
                          json.dumps(details, sort_keys=True, separators=(",", ":")),
                          previous_hash, digest, mac))

    def _last_event_hash(self) -> str:
        row = self._db.execute("SELECT event_hash FROM trust_events ORDER BY event_version DESC LIMIT 1").fetchone()
        return row[0] if row else ""

    def _write_meta(self, version: int, last_hash: str) -> None:
        payload = _canonical({"schema_version": REGISTRY_SCHEMA_VERSION,
                              "registry_version": version, "last_event_hash": last_hash})
        self._db.execute("UPDATE registry_meta SET registry_version=?, last_event_hash=?, mac=? WHERE id=1",
                         (version, last_hash, self._mac(payload)))

    def verify_integrity(self) -> bool:
        with self._lock:
            schema, version, last_hash, _ = self._meta()
            previous = ""
            events = self._db.execute("""SELECT event_version,event_type,device_id,key_id,
                occurred_at,details_json,previous_hash,event_hash,mac
                FROM trust_events ORDER BY event_version""").fetchall()
            for row in events:
                ev_version, kind, device_id, key_id, occurred, details_json, prev, digest, mac = row
                event = {"version": ev_version, "kind": kind, "device_id": device_id,
                         "key_id": key_id, "occurred_at": occurred,
                         "details": json.loads(details_json), "previous_hash": prev}
                expected_hash = hashlib.sha256(_canonical(event)).hexdigest()
                expected_mac = self._mac(_canonical({"event": event, "event_hash": expected_hash}))
                if prev != previous or digest != expected_hash or not hmac.compare_digest(mac, expected_mac):
                    return False
                previous = digest
            if len(events) != version or previous != last_hash:
                return False
            rows = self._db.execute("""SELECT device_id,key_id,name,public_key,protocol_version,key_agreement_public_key,state,
                permissions_json,allowed_domains_json,created_at,expires_at,record_version,mac FROM trusted_devices""").fetchall()
            try:
                for row in rows:
                    self._record_from_row(row)
            except Exception:
                return False
            return True

    def close(self) -> None:
        with self._lock:
            self._db.close()
