"""Explicit fail-closed policy for federated administrative authorities.

This module deliberately does not enroll, discover, or promote authorities.
The deployment must provision pinned records from an independently trusted
administrative channel. Synchronization permissions are never consulted.
"""
from __future__ import annotations

import errno
import hashlib
import hmac
import os
import re
import stat
import tempfile
import threading
import time
from pathlib import Path
from dataclasses import dataclass
from typing import Callable, Iterable

from orion_federation import FederatedDevice

AUTHORITY_REVOCATION = "federation:revoke"


@dataclass(frozen=True)
class PinnedFederationAuthority:
    device_id: str
    signing_key_id: str
    public_key_sha256: str
    capabilities: frozenset[str]
    not_before: int
    expires_at: int

    def valid(self) -> bool:
        return (
            isinstance(self.device_id, str)
            and 8 <= len(self.device_id) <= 80
            and isinstance(self.signing_key_id, str)
            and re.fullmatch(r"[0-9a-f]{64}", self.signing_key_id) is not None
            and isinstance(self.public_key_sha256, str)
            and re.fullmatch(r"[0-9a-f]{64}", self.public_key_sha256) is not None
            and isinstance(self.capabilities, frozenset)
            and bool(self.capabilities)
            and self.capabilities.issubset({AUTHORITY_REVOCATION})
            and type(self.not_before) is int and self.not_before > 0
            and type(self.expires_at) is int and self.expires_at > self.not_before
        )


class OrionFederationAuthorityPolicy:
    """Exact-key allowlist; caller owns secure provisioning and persistence.

    A matching device ID alone is insufficient: key ID and SHA-256 of the
    exact public-key bytes must also match. Expired, not-yet-valid, malformed,
    duplicate, and unprovisioned records fail closed.
    """

    def __init__(
        self,
        authorities: Iterable[PinnedFederationAuthority],
        *,
        now_seconds: Callable[[], int] | None = None,
        manifest_version: int = 0,
        manifest_issued_at: int = 0,
    ):
        if type(manifest_version) is not int or manifest_version < 0:
            raise ValueError("Version de manifeste invalide.")
        if type(manifest_issued_at) is not int or manifest_issued_at < 0:
            raise ValueError("Date du manifeste invalide.")
        self.manifest_version = manifest_version
        self.manifest_issued_at = manifest_issued_at
        records = tuple(authorities)
        if any(not isinstance(item, PinnedFederationAuthority) or not item.valid()
               for item in records):
            raise ValueError("Enregistrement d'autorité fédérée invalide.")
        ids = [item.device_id for item in records]
        if len(ids) != len(set(ids)):
            raise ValueError("Identité d'autorité dupliquée.")
        self._authorities = {item.device_id: item for item in records}
        self._now = now_seconds or (lambda: int(time.time()))

    def allows(self, device: FederatedDevice, capability: str) -> bool:
        if not isinstance(device, FederatedDevice) or not device.valid():
            return False
        if capability != AUTHORITY_REVOCATION:
            return False
        record = self._authorities.get(device.device_id)
        if record is None or capability not in record.capabilities:
            return False
        now = self._now()
        if type(now) is not int or not record.not_before <= now < record.expires_at:
            return False
        actual_key_id = device.signing_key_id
        actual_fingerprint = hashlib.sha256(device.signing_public_key).hexdigest()
        return (
            hmac.compare_digest(record.signing_key_id, actual_key_id)
            and hmac.compare_digest(record.public_key_sha256, actual_fingerprint)
        )

    def verify_revocation_issuer(self, device: FederatedDevice) -> bool:
        """Drop-in callback for OrionAuthenticatedTrustRegistry."""
        return self.allows(device, AUTHORITY_REVOCATION)

    @property
    def authority_device_ids(self) -> tuple[str, ...]:
        return tuple(sorted(self._authorities))



MAX_AUTHORITY_MANIFEST_BYTES = 64 * 1024
MAX_PINNED_AUTHORITIES = 32


def _reject_duplicate_json_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Clé JSON dupliquée dans le manifeste d'autorité.")
        result[key] = value
    return result


def decode_signed_authority_manifest(
    raw_manifest: bytes,
    *,
    verify_root_signature: Callable[[bytes, bytes], bool],
    now_seconds: Callable[[], int] | None = None,
) -> OrionFederationAuthorityPolicy:
    """Load a root-signed authority allowlist; the root key is supplied out of band.

    Envelope: {"payload": <object>, "signature_base64": <base64>}.
    The signature covers canonical UTF-8 JSON of payload, not the envelope.
    The manifest cannot introduce its own root key or grant capabilities other
    than federation:revoke. Duplicate JSON keys and unknown fields are rejected.
    """
    import base64
    import binascii
    import json

    if (not isinstance(raw_manifest, bytes) or not raw_manifest
        or len(raw_manifest) > MAX_AUTHORITY_MANIFEST_BYTES
        or not callable(verify_root_signature)):
        raise ValueError("Manifeste d'autorité absent, trop volumineux ou vérificateur invalide.")

    try:
        envelope = json.loads(
            raw_manifest.decode("utf-8"),
            object_pairs_hook=_reject_duplicate_json_keys,
            parse_constant=lambda _value: (_ for _ in ()).throw(ValueError("Constante JSON interdite.")),
        )
    except (UnicodeDecodeError, json.JSONDecodeError, ValueError):
        raise ValueError("Manifeste d'autorité JSON invalide.") from None

    if not isinstance(envelope, dict) or set(envelope) != {"payload", "signature_base64"}:
        raise ValueError("Enveloppe du manifeste d'autorité invalide.")
    payload = envelope["payload"]
    encoded_signature = envelope["signature_base64"]
    if not isinstance(payload, dict) or not isinstance(encoded_signature, str):
        raise ValueError("Contenu signé du manifeste invalide.")

    try:
        signature = base64.b64decode(encoded_signature, validate=True)
    except (ValueError, binascii.Error):
        raise ValueError("Signature du manifeste mal encodée.") from None
    if not 32 <= len(signature) <= 512:
        raise ValueError("Taille de signature du manifeste invalide.")
    if base64.b64encode(signature).decode("ascii") != encoded_signature:
        raise ValueError("Signature du manifeste non canonique.")

    schema_version = payload.get("schema_version")
    if type(schema_version) is not int:
        raise ValueError("Version du schéma de manifeste invalide.")
    if schema_version == 1:
        if set(payload) != {"schema_version", "authorities"}:
            raise ValueError("Champs du manifeste d'autorité non pris en charge.")
        manifest_version = 0
        manifest_issued_at = 0
    elif schema_version == 2:
        if (set(payload) != {"schema_version", "manifest_version", "issued_at", "authorities"}
            or type(payload["manifest_version"]) is not int or payload["manifest_version"] <= 0
            or type(payload["issued_at"]) is not int or payload["issued_at"] <= 0):
            raise ValueError("Version monotone ou date du manifeste invalide.")
        manifest_version = payload["manifest_version"]
        manifest_issued_at = payload["issued_at"]
    else:
        raise ValueError("Version ou champs du manifeste d'autorité non pris en charge.")
    entries = payload["authorities"]
    if not isinstance(entries, list) or len(entries) > MAX_PINNED_AUTHORITIES:
        raise ValueError("Liste des autorités absente ou trop volumineuse.")

    canonical_payload = __import__("json").dumps(
        payload, ensure_ascii=False, sort_keys=True,
        separators=(",", ":"), allow_nan=False,
    ).encode("utf-8")
    try:
        verified = verify_root_signature(canonical_payload, signature)
    except Exception:
        verified = False
    if verified is not True:
        raise PermissionError("Signature de la racine d'autorité invalide.")

    records = []
    expected_fields = {
        "device_id", "signing_key_id", "public_key_sha256",
        "capabilities", "not_before", "expires_at",
    }
    for entry in entries:
        if not isinstance(entry, dict) or set(entry) != expected_fields:
            raise ValueError("Enregistrement d'autorité incomplet ou contenant des champs inconnus.")
        capabilities = entry["capabilities"]
        if (not isinstance(capabilities, list)
            or any(not isinstance(item, str) for item in capabilities)
            or len(capabilities) != len(set(capabilities))):
            raise ValueError("Capacités d'autorité invalides ou dupliquées.")
        records.append(PinnedFederationAuthority(
            device_id=entry["device_id"],
            signing_key_id=entry["signing_key_id"],
            public_key_sha256=entry["public_key_sha256"],
            capabilities=frozenset(capabilities),
            not_before=entry["not_before"],
            expires_at=entry["expires_at"],
        ))
    return OrionFederationAuthorityPolicy(
        records, now_seconds=now_seconds,
        manifest_version=manifest_version,
        manifest_issued_at=manifest_issued_at,
    )


class OrionFederationAuthorityManifestStore:
    """Atomic, private persistence for root-signed monotonic authority manifests.

    This protects against accidental rollback, partial writes and unprivileged
    file edits. A software-only Termux filesystem cannot defeat an attacker who
    can restore the entire app data directory; deployments needing that threat
    model must anchor the high-water mark outside this directory.
    """

    def __init__(self, path: str | os.PathLike[str]):
        self.path = Path(path).expanduser()
        self._lock = threading.RLock()

    def _prepare_directory(self) -> None:
        parent = self.path.parent
        parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        if parent.is_symlink() or not parent.is_dir():
            raise PermissionError("Répertoire du manifeste non sûr.")
        metadata = parent.stat()
        if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
            raise PermissionError("Le répertoire du manifeste appartient à un autre utilisateur.")
        if metadata.st_mode & 0o077:
            raise PermissionError("Le répertoire du manifeste doit être privé (0700).")

    def _read_raw(self) -> bytes | None:
        flags = os.O_RDONLY
        if hasattr(os, "O_NOFOLLOW"):
            flags |= os.O_NOFOLLOW
        try:
            fd = os.open(str(self.path), flags)
        except FileNotFoundError:
            return None
        except OSError as error:
            if error.errno == errno.ELOOP:
                raise PermissionError("Le fichier du manifeste ne peut pas être un lien symbolique.") from None
            raise
        try:
            metadata = os.fstat(fd)
            if not stat.S_ISREG(metadata.st_mode):
                raise PermissionError("Le fichier du manifeste n'est pas un fichier régulier.")
            if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
                raise PermissionError("Le fichier du manifeste appartient à un autre utilisateur.")
            if metadata.st_mode & 0o077:
                raise PermissionError("Le fichier du manifeste doit être privé (0600).")
            if metadata.st_size <= 0 or metadata.st_size > MAX_AUTHORITY_MANIFEST_BYTES:
                raise ValueError("Taille du manifeste persistant invalide.")
            chunks = []
            remaining = MAX_AUTHORITY_MANIFEST_BYTES + 1
            while remaining > 0:
                chunk = os.read(fd, min(8192, remaining))
                if not chunk:
                    break
                chunks.append(chunk)
                remaining -= len(chunk)
            raw = b"".join(chunks)
            if len(raw) > MAX_AUTHORITY_MANIFEST_BYTES or len(raw) != metadata.st_size:
                raise ValueError("Lecture du manifeste persisté incohérente ou trop volumineuse.")
            return raw
        finally:
            os.close(fd)

    def read_raw(self) -> bytes | None:
        """Return the bounded signed envelope for an authenticated local peer."""
        with self._lock:
            self._prepare_directory()
            return self._read_raw()

    def load(
        self, *, verify_root_signature: Callable[[bytes, bytes], bool],
        now_seconds: Callable[[], int] | None = None,
    ) -> OrionFederationAuthorityPolicy | None:
        with self._lock:
            self._prepare_directory()
            raw = self._read_raw()
            if raw is None:
                return None
            policy = decode_signed_authority_manifest(
                raw, verify_root_signature=verify_root_signature,
                now_seconds=now_seconds,
            )
            if policy.manifest_version <= 0:
                raise ValueError("Le manifeste persistant doit utiliser le schéma monotone v2.")
            now = (now_seconds or (lambda: int(time.time())))()
            if (type(now) is not int or policy.manifest_issued_at > now + 300):
                raise ValueError("Le manifeste persistant porte une date d'émission future.")
            return policy

    def install(
        self, raw_manifest: bytes, *,
        verify_root_signature: Callable[[bytes, bytes], bool],
        now_seconds: Callable[[], int] | None = None,
        max_future_skew_seconds: int = 300,
    ) -> OrionFederationAuthorityPolicy:
        import fcntl

        if type(max_future_skew_seconds) is not int or not 0 <= max_future_skew_seconds <= 3600:
            raise ValueError("Tolérance temporelle invalide.")
        with self._lock:
            self._prepare_directory()
            lock_path = self.path.with_name(self.path.name + ".lock")
            flags = os.O_CREAT | os.O_RDWR
            if hasattr(os, "O_NOFOLLOW"):
                flags |= os.O_NOFOLLOW
            try:
                lock_fd = os.open(str(lock_path), flags, 0o600)
            except OSError as error:
                if error.errno == errno.ELOOP:
                    raise PermissionError("Le verrou du manifeste ne peut pas être un lien symbolique.") from None
                raise
            try:
                lock_stat = os.fstat(lock_fd)
                if (not stat.S_ISREG(lock_stat.st_mode) or lock_stat.st_mode & 0o077
                    or (hasattr(os, "getuid") and lock_stat.st_uid != os.getuid())):
                    raise PermissionError("Verrou du manifeste non sûr.")
                fcntl.flock(lock_fd, fcntl.LOCK_EX)
                candidate = decode_signed_authority_manifest(
                    raw_manifest, verify_root_signature=verify_root_signature,
                    now_seconds=now_seconds,
                )
                if candidate.manifest_version <= 0:
                    raise ValueError("Le manifeste doit utiliser le schéma monotone v2.")
                now = (now_seconds or (lambda: int(time.time())))()
                if (type(now) is not int or candidate.manifest_issued_at > now + max_future_skew_seconds
                    or candidate.manifest_issued_at <= 0):
                    raise ValueError("Date d'émission du manifeste invalide ou future.")
                previous_raw = self._read_raw()
                if previous_raw is not None:
                    previous = decode_signed_authority_manifest(
                        previous_raw, verify_root_signature=verify_root_signature,
                        now_seconds=now_seconds,
                    )
                    if previous.manifest_version <= 0:
                        raise ValueError("Le manifeste installé ne possède pas de version monotone.")
                    if candidate.manifest_version <= previous.manifest_version:
                        raise PermissionError("Retour arrière ou réinstallation de version refusé.")
                    if candidate.manifest_issued_at < previous.manifest_issued_at:
                        raise PermissionError("La date d'émission ne peut pas reculer.")
                fd, temporary = tempfile.mkstemp(
                    prefix=self.path.name + ".", suffix=".tmp", dir=str(self.path.parent)
                )
                try:
                    os.fchmod(fd, 0o600)
                    with os.fdopen(fd, "wb") as stream:
                        stream.write(raw_manifest)
                        stream.flush()
                        os.fsync(stream.fileno())
                    os.replace(temporary, self.path)
                    directory_fd = os.open(str(self.path.parent), os.O_RDONLY)
                    try:
                        os.fsync(directory_fd)
                    finally:
                        os.close(directory_fd)
                except Exception:
                    try:
                        os.unlink(temporary)
                    except OSError:
                        pass
                    raise
                return candidate
            finally:
                try:
                    fcntl.flock(lock_fd, fcntl.LOCK_UN)
                finally:
                    os.close(lock_fd)
