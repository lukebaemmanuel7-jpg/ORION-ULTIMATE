"""Termux software-backed P-256 federation identity and ECDH key store.

Private keys are encrypted at rest with AES-256-GCM using separate 0600
software key files in Termux's private HOME. This is app-private software
protection, NOT Android Keystore or hardware-backed custody. Private material
is decrypted only in process memory and is never exported by this API.
"""
from __future__ import annotations

import os
from pathlib import Path
import re
import stat
import hashlib

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from orion_federation import FederatedDevice
from orion_sync_ecdsa import der_signature_to_raw
from orion_sync_key_schedule import derive_pairwise_sync_key
from orion_termux_key_provider import TermuxSoftwareKeyProvider


MAGIC = b"ORION-TERMUX-FED-KEY-V1"
NONCE_BYTES = 12
_DEVICE = re.compile(r"[A-Za-z0-9._-]{8,80}")
_PURPOSES = frozenset({"signing", "agreement"})


class TermuxFederationKeyStore:
    HARDWARE_BACKED = False
    PRIVATE_MATERIAL_EXPORTABLE = True

    def __init__(self, private_directory: str | Path):
        self.directory = Path(private_directory).expanduser()
        try:
            self.directory.mkdir(parents=True, exist_ok=True, mode=0o700)
        except FileExistsError:
            pass
        cursor = self.directory.absolute()
        while cursor != cursor.parent:
            info = cursor.lstat()
            if stat.S_ISLNK(info.st_mode):
                raise RuntimeError("Chemin de clés fédérées contenant un lien symbolique.")
            cursor = cursor.parent
        self._software_keys = TermuxSoftwareKeyProvider(self.directory)
        self._software_keys._validate_directory()

    def create_or_load_identity(self, device_id: str, display_name: str) -> FederatedDevice:
        self._validate_identity_fields(device_id, display_name)
        signing_path = self._private_key_path(device_id, "signing")
        agreement_path = self._private_key_path(device_id, "agreement")
        signing_exists = signing_path.exists() or signing_path.is_symlink()
        agreement_exists = agreement_path.exists() or agreement_path.is_symlink()
        if signing_exists != agreement_exists:
            raise RuntimeError("Identité Termux partielle; aucun remplacement automatique des clés.")
        if signing_exists:
            return self.load_identity(device_id, display_name)
        signing = self._load_or_create_private_key(device_id, "signing")
        agreement = self._load_or_create_private_key(device_id, "agreement")
        return self._build_identity(device_id, display_name, signing, agreement)

    def load_identity(self, device_id: str, display_name: str) -> FederatedDevice:
        self._validate_identity_fields(device_id, display_name)
        signing = self._load_existing_private_key(device_id, "signing")
        agreement = self._load_existing_private_key(device_id, "agreement")
        return self._build_identity(device_id, display_name, signing, agreement)

    def _build_identity(self, device_id, display_name, signing, agreement):
        return FederatedDevice(
            device_id, display_name, self._public_bytes(signing), protocol_version=2,
            key_agreement_public_key=self._public_bytes(agreement),
        )

    def sign(self, device_id: str, message: bytes) -> bytes:
        self._validate_device_id(device_id)
        if not isinstance(message, bytes) or not 1 <= len(message) <= 6 * 1024 * 1024:
            raise ValueError("Message de signature vide ou trop volumineux.")
        key = self._load_existing_private_key(device_id, "signing")
        der = key.sign(message, ec.ECDSA(hashes.SHA256()))
        return der_signature_to_raw(der)

    def derive_shared_secret(self, device_id: str, peer_public_key_x509: bytes) -> bytes:
        self._validate_device_id(device_id)
        peer = serialization.load_der_public_key(peer_public_key_x509)
        if not isinstance(peer, ec.EllipticCurvePublicKey) or not isinstance(peer.curve, ec.SECP256R1):
            raise ValueError("Clé ECDH distante secp256r1 obligatoire.")
        private = self._load_existing_private_key(device_id, "agreement")
        secret = private.exchange(ec.ECDH(), peer)
        if len(secret) != 32:
            raise ValueError("Secret ECDH P-256 inattendu.")
        return secret

    def derive_sync_key(
        self, *, local_device: FederatedDevice, peer_device: FederatedDevice,
        sender_device_id: str, recipient_device_id: str, key_version: int,
    ) -> bytes:
        if (not local_device.valid() or not peer_device.valid()
            or local_device.protocol_version != 2 or peer_device.protocol_version != 2
            or self._public_bytes(self._load_existing_private_key(local_device.device_id, "agreement"))
                != local_device.key_agreement_public_key):
            raise PermissionError("Identité ECDH locale non liée à la clé privée Termux.")
        if {sender_device_id, recipient_device_id} != {local_device.device_id, peer_device.device_id}:
            raise PermissionError("Direction étrangère à la paire approuvée.")
        secret = bytearray(self.derive_shared_secret(
            local_device.device_id, peer_device.key_agreement_public_key
        ))
        try:
            return derive_pairwise_sync_key(
                bytes(secret),
                local_device_id=local_device.device_id,
                peer_device_id=peer_device.device_id,
                local_signing_key_id=local_device.signing_key_id,
                peer_signing_key_id=peer_device.signing_key_id,
                sender_device_id=sender_device_id,
                recipient_device_id=recipient_device_id,
                key_version=key_version,
            )
        finally:
            secret[:] = b"\x00" * len(secret)

    def _private_key_path(self, device_id: str, purpose: str) -> Path:
        self._validate_device_id(device_id)
        if purpose not in _PURPOSES:
            raise ValueError("Usage de clé fédérée invalide.")
        return self.directory / f"federation-{purpose}-{hashlib.sha256(device_id.encode()).hexdigest()[:24]}.enc"

    def _load_existing_private_key(self, device_id: str, purpose: str):
        return self._read_private_key(self._private_key_path(device_id, purpose), device_id, purpose)

    def _load_or_create_private_key(self, device_id: str, purpose: str):
        path = self._private_key_path(device_id, purpose)
        try:
            return self._read_private_key(path, device_id, purpose)
        except FileNotFoundError:
            private = ec.generate_private_key(ec.SECP256R1())
            clear = bytearray(private.private_bytes(
                serialization.Encoding.DER,
                serialization.PrivateFormat.PKCS8,
                serialization.NoEncryption(),
            ))
            try:
                encryption_key = self._encryption_key(device_id, purpose)
                nonce = os.urandom(NONCE_BYTES)
                aad = self._aad(device_id, purpose)
                encrypted = MAGIC + nonce + AESGCM(encryption_key).encrypt(nonce, bytes(clear), aad)
                flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
                flags |= getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_CLOEXEC", 0)
                try:
                    fd = os.open(path, flags, 0o600)
                except FileExistsError:
                    return self._read_private_key(path, device_id, purpose)
                try:
                    view = memoryview(encrypted)
                    while view:
                        written = os.write(fd, view)
                        if written <= 0:
                            raise OSError("Écriture incomplète de la clé fédérée.")
                        view = view[written:]
                    os.fsync(fd)
                except Exception:
                    os.close(fd)
                    try:
                        path.unlink()
                    except OSError:
                        pass
                    raise
                else:
                    os.close(fd)
                return self._read_private_key(path, device_id, purpose)
            finally:
                clear[:] = b"\x00" * len(clear)

    def _read_private_key(self, path: Path, device_id: str, purpose: str):
        flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_CLOEXEC", 0)
        fd = os.open(path, flags)
        try:
            info = os.fstat(fd)
            if (not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid()
                or stat.S_IMODE(info.st_mode) != 0o600):
                raise PermissionError("Fichier de clé fédérée non sûr.")
            chunks = []
            while True:
                block = os.read(fd, 4096)
                if not block:
                    break
                chunks.append(block)
                if sum(map(len, chunks)) > 4096:
                    raise ValueError("Fichier de clé fédérée trop volumineux.")
            encrypted = b"".join(chunks)
        finally:
            os.close(fd)
        if len(encrypted) < len(MAGIC) + NONCE_BYTES + 16 or not encrypted.startswith(MAGIC):
            raise ValueError("Enveloppe de clé fédérée invalide.")
        nonce = encrypted[len(MAGIC):len(MAGIC) + NONCE_BYTES]
        key = self._encryption_key(device_id, purpose)
        clear = bytearray(AESGCM(key).decrypt(
            nonce, encrypted[len(MAGIC) + NONCE_BYTES:], self._aad(device_id, purpose)
        ))
        try:
            private = serialization.load_der_private_key(bytes(clear), password=None)
            if not isinstance(private, ec.EllipticCurvePrivateKey) or not isinstance(private.curve, ec.SECP256R1):
                raise ValueError("Clé privée fédérée non P-256.")
            return private
        finally:
            clear[:] = b"\x00" * len(clear)

    def _encryption_key(self, device_id: str, purpose: str) -> bytes:
        key_id = f"fed-{purpose}-{hashlib.sha256(device_id.encode()).hexdigest()[:16]}"
        return self._software_keys.get_key("encryption", key_id=key_id, version=1)

    @staticmethod
    def _aad(device_id: str, purpose: str) -> bytes:
        return f"ORION-TERMUX-FED-KEY-V1\n{device_id}\n{purpose}".encode("ascii")

    @staticmethod
    def _public_bytes(private_key) -> bytes:
        return private_key.public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )

    @staticmethod
    def _validate_device_id(device_id: str) -> None:
        if not isinstance(device_id, str) or not _DEVICE.fullmatch(device_id):
            raise ValueError("Identifiant d'appareil invalide.")

    @classmethod
    def _validate_identity_fields(cls, device_id: str, display_name: str) -> None:
        cls._validate_device_id(device_id)
        if (not isinstance(display_name, str) or not 1 <= len(display_name) <= 80
            or any(ord(ch) < 32 or ord(ch) == 127 for ch in display_name)):
            raise ValueError("Nom d'appareil invalide.")



class TermuxFederationIdentityService:
    """Persist a stable non-secret device ID beside the encrypted software keys."""

    def __init__(self, private_directory: str | Path):
        self.store = TermuxFederationKeyStore(private_directory)
        self.directory = self.store.directory
        self.identity_path = self.directory / "federation-device-id"

    def load_or_create_identity(self, display_name: str) -> FederatedDevice:
        path = self.identity_path
        try:
            fd = os.open(path, os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0)
                         | getattr(os, "O_CLOEXEC", 0))
        except FileNotFoundError:
            device_id = "termux-" + __import__("uuid").uuid4().hex
            flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
            flags |= getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_CLOEXEC", 0)
            try:
                fd = os.open(path, flags, 0o600)
            except FileExistsError:
                return self.load_or_create_identity(display_name)
            try:
                view = memoryview(device_id.encode("ascii"))
                while view:
                    written = os.write(fd, view)
                    if written <= 0:
                        raise OSError("Écriture incomplète de l'identité Termux.")
                    view = view[written:]
                os.fsync(fd)
            except Exception:
                os.close(fd)
                try:
                    path.unlink()
                except OSError:
                    pass
                raise
            else:
                os.close(fd)
            return self.store.create_or_load_identity(device_id, display_name)
        try:
            info = os.fstat(fd)
            if (not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid()
                or stat.S_IMODE(info.st_mode) != 0o600):
                raise PermissionError("Fichier d'identité Termux non sûr.")
            raw = os.read(fd, 128)
            if os.read(fd, 1):
                raise ValueError("Identifiant Termux trop volumineux.")
        finally:
            os.close(fd)
        try:
            device_id = raw.decode("ascii")
        except UnicodeDecodeError as exc:
            raise ValueError("Identifiant Termux non ASCII.") from exc
        self.store._validate_device_id(device_id)
        return self.store.load_identity(device_id, display_name)
