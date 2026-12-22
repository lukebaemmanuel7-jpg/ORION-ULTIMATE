"""Production cryptographic primitives for Termux ORION sync.

Private identity material is encrypted at rest with Scrypt + AES-256-GCM.
The passphrase must be obtained from a secure user prompt; never hard-code it.
"""
from __future__ import annotations
import base64, hashlib, json, os
from pathlib import Path
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.scrypt import Scrypt
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

_MAGIC = b"ORION-ID-1"
_AAD = b"ORION-TERMUX-IDENTITY-v1"

class TermuxSyncIdentity:
    def __init__(self, signing_private, agreement_private):
        self.signing_private = signing_private
        self.agreement_private = agreement_private

    @classmethod
    def generate(cls):
        return cls(
            ec.generate_private_key(ec.SECP256R1()),
            ec.generate_private_key(ec.SECP256R1())
        )

    @staticmethod
    def _public_bytes(key):
        return key.public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo
        )

    @property
    def signing_public_key(self):
        return self._public_bytes(self.signing_private)

    @property
    def agreement_public_key(self):
        return self._public_bytes(self.agreement_private)

    @property
    def fingerprint(self):
        material = self.signing_public_key + self.agreement_public_key
        return hashlib.sha256(material).hexdigest()

    def sign(self, message: bytes) -> bytes:
        return self.signing_private.sign(message, ec.ECDSA(hashes.SHA256()))

    @staticmethod
    def verify(signing_public_key: bytes, message: bytes, signature: bytes) -> bool:
        try:
            key = serialization.load_der_public_key(signing_public_key)
            if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
                return False
            key.verify(signature, message, ec.ECDSA(hashes.SHA256()))
            return True
        except Exception:
            return False

    def derive_shared_key(self, peer_agreement_public_key: bytes, *, salt: bytes, session_id: str) -> bytes:
        if not isinstance(salt, bytes) or len(salt) != 32 or not session_id or len(session_id) > 128:
            raise ValueError("Paramètres d'accord de clé invalides.")
        peer = serialization.load_der_public_key(peer_agreement_public_key)
        if not isinstance(peer, ec.EllipticCurvePublicKey) or not isinstance(peer.curve, ec.SECP256R1):
            raise ValueError("La clé publique du pair n'est pas P-256.")
        shared = self.agreement_private.exchange(ec.ECDH(), peer)
        return HKDF(algorithm=hashes.SHA256(), length=32, salt=salt,
                    info=("ORION-SYNC-v1:" + session_id).encode()).derive(shared)

    def save_encrypted(self, path, passphrase: str) -> None:
        if not isinstance(passphrase, str) or len(passphrase) < 12:
            raise ValueError("Phrase secrète trop courte (12 caractères minimum).")
        payload = {
            "signing": base64.b64encode(self.signing_private.private_bytes(
                serialization.Encoding.DER, serialization.PrivateFormat.PKCS8,
                serialization.NoEncryption())).decode(),
            "agreement": base64.b64encode(self.agreement_private.private_bytes(
                serialization.Encoding.DER, serialization.PrivateFormat.PKCS8,
                serialization.NoEncryption())).decode()
        }
        salt, nonce = os.urandom(16), os.urandom(12)
        key = Scrypt(salt=salt, length=32, n=2**15, r=8, p=1).derive(passphrase.encode())
        ciphertext = AESGCM(key).encrypt(nonce, json.dumps(payload, separators=(",", ":")).encode(), _AAD)
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        if target.is_symlink():
            raise ValueError("Le coffre d'identité ne peut pas être un lien symbolique.")
        temp = target.with_name(target.name + "." + os.urandom(8).hex() + ".tmp")
        flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
        descriptor = os.open(temp, flags, 0o600)
        try:
            with os.fdopen(descriptor, "wb") as stream:
                stream.write(_MAGIC + salt + nonce + ciphertext)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temp, target)
            os.chmod(target, 0o600)
        finally:
            temp.unlink(missing_ok=True)

    @classmethod
    def load_encrypted(cls, path, passphrase: str):
        target = Path(path)
        if target.is_symlink():
            raise ValueError("Le coffre d'identité ne peut pas être un lien symbolique.")
        descriptor = os.open(target, os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0))
        with os.fdopen(descriptor, "rb") as stream:
            raw = stream.read(1_048_577)
        if len(raw) > 1_048_576:
            raise ValueError("Coffre d'identité trop volumineux.")
        if len(raw) < len(_MAGIC) + 16 + 12 + 16 or not raw.startswith(_MAGIC):
            raise ValueError("Coffre d'identité ORION invalide.")
        offset = len(_MAGIC)
        salt, nonce, ciphertext = raw[offset:offset+16], raw[offset+16:offset+28], raw[offset+28:]
        key = Scrypt(salt=salt, length=32, n=2**15, r=8, p=1).derive(passphrase.encode())
        clear = AESGCM(key).decrypt(nonce, ciphertext, _AAD)
        payload = json.loads(clear.decode())
        signing = serialization.load_der_private_key(base64.b64decode(payload["signing"]), None)
        agreement = serialization.load_der_private_key(base64.b64decode(payload["agreement"]), None)
        if not isinstance(signing, ec.EllipticCurvePrivateKey) or not isinstance(agreement, ec.EllipticCurvePrivateKey):
            raise ValueError("Type de clé privée inattendu.")
        if not isinstance(signing.curve, ec.SECP256R1) or not isinstance(agreement.curve, ec.SECP256R1):
            raise ValueError("Courbe de clé non autorisée.")
        return cls(signing, agreement)

class AesGcmInboxCodec:
    """Injectable authenticated encryption codec for SQLiteSyncInboxStore."""
    def __init__(self, key: bytes):
        if not isinstance(key, bytes) or len(key) != 32:
            raise ValueError("Une clé AES-256 de 32 octets est obligatoire.")
        self._key = key

    def encrypt(self, plaintext: bytes) -> bytes:
        nonce = os.urandom(12)
        return b"OGCM1" + nonce + AESGCM(self._key).encrypt(nonce, plaintext, b"ORION-SYNC-INBOX-v1")

    def decrypt(self, envelope: bytes) -> bytes:
        if not isinstance(envelope, bytes) or len(envelope) < 33 or not envelope.startswith(b"OGCM1"):
            raise ValueError("Enveloppe AES-GCM invalide.")
        return AESGCM(self._key).decrypt(envelope[5:17], envelope[17:], b"ORION-SYNC-INBOX-v1")


def build_pairing_bundle(identity: TermuxSyncIdentity, device_id: str, display_name: str,
                         key_id: str = "termux-p256-v1") -> str:
    """Export public identity only; the receiver must display and compare the fingerprint."""
    if not isinstance(identity, TermuxSyncIdentity) or not __import__("re").fullmatch(r"[A-Za-z0-9_.-]{1,128}", device_id or ""):
        raise ValueError("Identité de jumelage invalide.")
    if not display_name or len(display_name) > 120 or not __import__("re").fullmatch(r"[A-Za-z0-9_.-]{1,128}", key_id or ""):
        raise ValueError("Métadonnées de jumelage invalides.")
    signing, agreement = identity.signing_public_key, identity.agreement_public_key
    fingerprint = hashlib.sha256(signing + agreement).hexdigest()
    return json.dumps({
        "version": 1, "device_id": device_id, "display_name": display_name,
        "key_id": key_id, "signing_public_key_base64": base64.b64encode(signing).decode(),
        "agreement_public_key_base64": base64.b64encode(agreement).decode(),
        "fingerprint_sha256": fingerprint
    }, sort_keys=True, separators=(",", ":"))

def approve_pairing_bundle(raw: str, *, expected_fingerprint: str, user_approved: bool):
    """Parse a QR/manual bundle only after an explicit out-of-band fingerprint approval."""
    from orion_federation import FederatedDevice
    if user_approved is not True:
        raise PermissionError("Le jumelage exige une approbation explicite de l'utilisateur.")
    if not isinstance(raw, str) or len(raw) > 16_384:
        raise ValueError("Code de jumelage hors limites.")
    value = json.loads(raw)
    if not isinstance(value, dict) or value.get("version") != 1:
        raise ValueError("Version de jumelage non prise en charge.")
    signing = base64.b64decode(value["signing_public_key_base64"], validate=True)
    agreement = base64.b64decode(value["agreement_public_key_base64"], validate=True)
    fingerprint = hashlib.sha256(signing + agreement).hexdigest()
    if not isinstance(expected_fingerprint, str) or not hmac_compare(fingerprint, expected_fingerprint.lower()):
        raise PermissionError("L'empreinte affichée ne correspond pas à la clé reçue.")
    device = FederatedDevice(
        value["device_id"], value["display_name"], signing,
        value["key_id"], agreement
    )
    if not device.valid():
        raise ValueError("Identité distante invalide.")
    return device

def hmac_compare(left: str, right: str) -> bool:
    import hmac
    return hmac.compare_digest(left, right)


def load_or_create_storage_key(path, passphrase: str) -> bytes:
    """Derive a stable 256-bit local SQLite-envelope key from a user passphrase."""
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    if not isinstance(passphrase, str) or len(passphrase) < 12:
        raise ValueError("Phrase secrète trop courte.")
    if target.is_symlink():
        raise ValueError("Le fichier de sel ne peut pas être un lien symbolique.")
    if target.exists():
        flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0)
        descriptor = os.open(target, flags)
        with os.fdopen(descriptor, "rb") as stream:
            salt = stream.read(17)
        if len(salt) != 16:
            raise ValueError("Sel du coffre de synchronisation invalide.")
    else:
        salt = os.urandom(16)
        temp = target.with_name(target.name + "." + os.urandom(8).hex() + ".tmp")
        flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
        descriptor = os.open(temp, flags, 0o600)
        try:
            with os.fdopen(descriptor, "wb") as stream:
                stream.write(salt)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temp, target)
            os.chmod(target, 0o600)
        finally:
            temp.unlink(missing_ok=True)
    return Scrypt(salt=salt, length=32, n=2**15, r=8, p=1).derive(passphrase.encode())


def build_encrypted_sync_envelope(identity: TermuxSyncIdentity, sender_device_id: str,
                                  sender_display_name: str, sender_key_id: str,
                                  recipient, batch_id: str, plaintext_json: bytes,
                                  sequence: int = 0, session_id: str | None = None) -> bytes:
    """Create an Android-compatible ECDH/HKDF/AES-GCM signed outbox envelope."""
    import secrets
    from orion_federation import FederatedDevice
    from orion_sync_protocol import build_signed_sync_message, MAX_PAYLOAD_BYTES
    if not isinstance(identity, TermuxSyncIdentity) or not isinstance(recipient, FederatedDevice):
        raise TypeError("Identités ORION valides obligatoires.")
    if not recipient.valid() or not recipient.agreement_public_key:
        raise ValueError("Le pair doit posséder une clé ECDH approuvée.")
    if not isinstance(batch_id, str) or not batch_id or len(batch_id) > 128:
        raise ValueError("Identifiant de lot invalide.")
    if not isinstance(plaintext_json, bytes) or not 1 <= len(plaintext_json) <= 700_000:
        raise ValueError("Données DATA hors limites.")
    session = session_id or __import__("base64").urlsafe_b64encode(secrets.token_bytes(24)).decode().rstrip("=")
    if not __import__("re").fullmatch(r"[A-Za-z0-9_-]{16,128}", session):
        raise ValueError("Identifiant de session invalide.")
    salt, nonce = os.urandom(32), os.urandom(12)
    key = identity.derive_shared_key(recipient.agreement_public_key, salt=salt, session_id=session)
    ciphertext = AESGCM(key).encrypt(nonce, plaintext_json, b"ORION-SYNC-PAYLOAD-v1")
    key = b""
    wrapper = json.dumps({
        "batch_id": batch_id, "session_id": session,
        "salt_base64": base64.b64encode(salt).decode("ascii"),
        "encrypted_payload_base64": base64.b64encode(nonce + ciphertext).decode("ascii")
    }, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    sender = FederatedDevice(
        sender_device_id, sender_display_name, identity.signing_public_key,
        sender_key_id, identity.agreement_public_key
    )
    return build_signed_sync_message(
        wrapper, sender=sender, recipient_device_id=recipient.device_id,
        session_id=session, sequence=sequence, signer=identity.sign
    )

def decrypt_verified_sync_payload(identity: TermuxSyncIdentity, peer, verified_message) -> tuple[str, bytes]:
    """Decrypt a previously signature-verified Android/Termux message wrapper."""
    from orion_federation import FederatedDevice
    from orion_sync_protocol import MAX_PAYLOAD_BYTES
    if not isinstance(identity, TermuxSyncIdentity) or not isinstance(peer, FederatedDevice):
        raise TypeError("Identités ORION invalides.")
    if not peer.valid() or not peer.agreement_public_key:
        raise ValueError("Clé ECDH du pair absente.")
    wrapper = json.loads(verified_message.payload.decode("utf-8"))
    batch_id, session = wrapper.get("batch_id"), wrapper.get("session_id")
    if not isinstance(batch_id, str) or not batch_id or session != verified_message.session_id:
        raise ValueError("En-tête DATA chiffré incohérent.")
    salt = base64.b64decode(wrapper["salt_base64"], validate=True)
    encrypted = base64.b64decode(wrapper["encrypted_payload_base64"], validate=True)
    if len(salt) != 32 or not 28 <= len(encrypted) <= MAX_PAYLOAD_BYTES + 28:
        raise ValueError("Charge utile chiffrée hors limites.")
    key = identity.derive_shared_key(peer.agreement_public_key, salt=salt, session_id=session)
    try:
        clear = AESGCM(key).decrypt(encrypted[:12], encrypted[12:], b"ORION-SYNC-PAYLOAD-v1")
    finally:
        key = b""
    return batch_id, clear
