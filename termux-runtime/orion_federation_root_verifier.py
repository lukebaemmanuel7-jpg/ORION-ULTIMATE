"""Out-of-band pinned P-256 root-key loader for authority manifests.

The root fingerprint must be obtained through an independent trusted channel.
This module never accepts a root key embedded in the signed manifest.
"""
from __future__ import annotations

import errno
import hashlib
import os
import stat
from pathlib import Path

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec


MAX_ROOT_KEY_BYTES = 16 * 1024
MAX_ROOT_SIGNATURE_BYTES = 80


def _read_private_file(path: str | os.PathLike[str]) -> bytes:
    target = Path(path).expanduser()
    flags = os.O_RDONLY | getattr(os, "O_CLOEXEC", 0) | getattr(os, "O_NOFOLLOW", 0)
    try:
        fd = os.open(str(target), flags)
    except OSError as error:
        if error.errno == errno.ELOOP:
            raise PermissionError("La clé racine ne peut pas être un lien symbolique.") from None
        raise
    try:
        info = os.fstat(fd)
        if not stat.S_ISREG(info.st_mode):
            raise PermissionError("La clé racine doit être un fichier régulier.")
        if hasattr(os, "getuid") and info.st_uid != os.getuid():
            raise PermissionError("La clé racine appartient à un autre utilisateur.")
        if info.st_mode & 0o077:
            raise PermissionError("Le fichier de clé racine doit être privé (0600).")
        if not 1 <= info.st_size <= MAX_ROOT_KEY_BYTES:
            raise ValueError("Taille du fichier de clé racine invalide.")
        raw = bytearray()
        while len(raw) <= MAX_ROOT_KEY_BYTES:
            chunk = os.read(fd, min(4096, MAX_ROOT_KEY_BYTES + 1 - len(raw)))
            if not chunk:
                break
            raw.extend(chunk)
        if len(raw) != info.st_size or len(raw) > MAX_ROOT_KEY_BYTES:
            raise ValueError("Lecture de clé racine incohérente.")
        return bytes(raw)
    finally:
        os.close(fd)


def load_p256_root_verifier(
    path: str | os.PathLike[str], expected_sha256: str
):
    """Return (verifier_callback, canonical_public_key_pem, fingerprint)."""
    import re

    if not isinstance(expected_sha256, str) or re.fullmatch(r"[0-9a-f]{64}", expected_sha256) is None:
        raise ValueError("Empreinte SHA-256 racine obligatoire (64 caractères hexadécimaux minuscules).")
    raw = _read_private_file(path)
    try:
        key = serialization.load_pem_public_key(raw)
    except (TypeError, ValueError):
        raise ValueError("Clé publique racine PEM invalide.") from None
    if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
        raise ValueError("La racine d'autorité doit être une clé publique ECDSA P-256.")
    canonical_der = key.public_bytes(
        serialization.Encoding.DER,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    fingerprint = hashlib.sha256(canonical_der).hexdigest()
    if not __import__("hmac").compare_digest(fingerprint, expected_sha256):
        raise PermissionError("L'empreinte de la clé racine ne correspond pas à la valeur approuvée.")
    canonical_pem = key.public_bytes(
        serialization.Encoding.PEM,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )

    def verify(payload: bytes, signature: bytes) -> bool:
        if (not isinstance(payload, bytes) or not payload or len(payload) > 64 * 1024
            or not isinstance(signature, bytes)
            or not 8 <= len(signature) <= MAX_ROOT_SIGNATURE_BYTES):
            return False
        try:
            key.verify(signature, payload, ec.ECDSA(hashes.SHA256()))
            return True
        except (InvalidSignature, ValueError, TypeError):
            return False

    return verify, canonical_pem, fingerprint




def _validate_persisted_federation_directories(data_root: str | os.PathLike[str]) -> Path:
    root = Path(data_root).expanduser()
    directories = (
        root, root / "data", root / "data" / "security",
        root / "data" / "security" / "federation",
    )
    for directory in directories:
        if directory.is_symlink() or not directory.is_dir():
            raise PermissionError("Répertoire de confiance absent ou non sûr.")
        metadata = directory.stat()
        if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
            raise PermissionError("Répertoire de confiance appartenant à un autre utilisateur.")
        if metadata.st_mode & 0o077:
            raise PermissionError("Répertoire de confiance non privé (0700).")
    return directories[-1]


def load_persisted_root_public_key_x509(data_root: str | os.PathLike[str]) -> bytes:
    """Return the canonical DER public root key for the authenticated local bridge."""
    directory = _validate_persisted_federation_directories(data_root)
    key_path = directory / "authority-root-public.pem"
    raw = _read_private_file(key_path)
    try:
        key = serialization.load_pem_public_key(raw)
    except (TypeError, ValueError):
        raise ValueError("Clé publique racine persistée invalide.") from None
    if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
        raise ValueError("La racine persistée doit être P-256.")
    return key.public_bytes(
        serialization.Encoding.DER,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )


def load_persisted_root_verifier(
    data_root: str | os.PathLike[str], expected_sha256: str
):
    """Reload the write-once root key while requiring its independently pinned fingerprint."""
    directory = _validate_persisted_federation_directories(data_root)
    key_path = directory / "authority-root-public.pem"
    verifier, _canonical_pem, fingerprint = load_p256_root_verifier(
        key_path, expected_sha256
    )
    return verifier, fingerprint

def read_signed_manifest_file(path: str | os.PathLike[str]) -> bytes:
    """Read a bounded owner-only manifest without following symlinks."""
    target = Path(path).expanduser()
    flags = os.O_RDONLY | getattr(os, "O_CLOEXEC", 0) | getattr(os, "O_NOFOLLOW", 0)
    try:
        fd = os.open(str(target), flags)
    except OSError as error:
        if error.errno == errno.ELOOP:
            raise PermissionError("Le manifeste ne peut pas être un lien symbolique.") from None
        raise
    try:
        info = os.fstat(fd)
        if not stat.S_ISREG(info.st_mode):
            raise PermissionError("Le manifeste doit être un fichier régulier.")
        if hasattr(os, "getuid") and info.st_uid != os.getuid():
            raise PermissionError("Le manifeste appartient à un autre utilisateur.")
        if info.st_mode & 0o077:
            raise PermissionError("Le manifeste doit être privé (0600).")
        if not 1 <= info.st_size <= 64 * 1024:
            raise ValueError("Taille du manifeste invalide.")
        chunks = bytearray()
        while len(chunks) <= 64 * 1024:
            block = os.read(fd, min(8192, 64 * 1024 + 1 - len(chunks)))
            if not block:
                break
            chunks.extend(block)
        if len(chunks) != info.st_size or len(chunks) > 64 * 1024:
            raise ValueError("Lecture du manifeste incohérente.")
        return bytes(chunks)
    finally:
        os.close(fd)

def persist_root_key_once(data_root: str | os.PathLike[str], pem: bytes, fingerprint: str) -> Path:
    """Persist a root key once; replacement requires a separate rotation ceremony."""
    import re

    if not isinstance(pem, bytes) or not pem or len(pem) > MAX_ROOT_KEY_BYTES:
        raise ValueError("Clé racine PEM absente ou trop volumineuse.")
    if not isinstance(fingerprint, str) or re.fullmatch(r"[0-9a-f]{64}", fingerprint) is None:
        raise ValueError("Empreinte racine invalide.")

    # Validate the pair at this persistence boundary as well as at the CLI.
    # Otherwise a caller could permanently pin a mismatched fingerprint or a
    # non-P256 key and poison the write-once slot before normal verification.
    try:
        root_key = serialization.load_pem_public_key(pem)
    except (TypeError, ValueError):
        raise ValueError("Clé publique racine PEM invalide.") from None
    if not isinstance(root_key, ec.EllipticCurvePublicKey) or not isinstance(root_key.curve, ec.SECP256R1):
        raise ValueError("La racine d'autorité doit être une clé publique ECDSA P-256.")
    canonical_pem = root_key.public_bytes(
        serialization.Encoding.PEM,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    canonical_der = root_key.public_bytes(
        serialization.Encoding.DER,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    actual_fingerprint = hashlib.sha256(canonical_der).hexdigest()
    if canonical_pem != pem:
        raise ValueError("La clé racine PEM doit être au format canonique SubjectPublicKeyInfo.")
    if not __import__("hmac").compare_digest(actual_fingerprint, fingerprint):
        raise PermissionError("L'empreinte SHA-256 ne correspond pas à la clé racine fournie.")

    root = Path(data_root).expanduser()
    root.mkdir(parents=True, exist_ok=True, mode=0o700)
    directories = (
        root,
        root / "data",
        root / "data" / "security",
        root / "data" / "security" / "federation",
    )
    for directory in directories:
        directory.mkdir(exist_ok=True, mode=0o700)
        if directory.is_symlink() or not directory.is_dir():
            raise PermissionError("Répertoire de confiance non sûr.")
        info = directory.stat()
        if hasattr(os, "getuid") and info.st_uid != os.getuid():
            raise PermissionError("Répertoire de confiance appartenant à un autre utilisateur.")
        if info.st_mode & 0o077:
            raise PermissionError("Répertoire de confiance non privé.")

    security = directories[-1]
    target = security / "authority-root-public.pem"
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
    flags |= getattr(os, "O_NOFOLLOW", 0)
    flags |= getattr(os, "O_CLOEXEC", 0)

    try:
        fd = os.open(str(target), flags, 0o600)
    except FileExistsError:
        existing = _read_private_file(target)
        if existing != pem:
            raise PermissionError(
                "Une racine existe déjà; utiliser une procédure de rotation distincte."
            )
        return target

    created_info = os.fstat(fd)
    try:
        view = memoryview(pem)
        while view:
            written = os.write(fd, view)
            if written <= 0:
                raise OSError("Écriture incomplète de la clé racine.")
            view = view[written:]
        os.fsync(fd)
    except BaseException:
        os.close(fd)
        try:
            current = os.stat(target, follow_symlinks=False)
            if (current.st_dev, current.st_ino) == (
                created_info.st_dev, created_info.st_ino
            ):
                os.unlink(target)
        except OSError:
            pass
        raise
    else:
        os.close(fd)

    if _read_private_file(target) != pem:
        raise IOError("Vérification de la clé racine après écriture échouée.")

    directory_fd = os.open(
        str(security),
        os.O_RDONLY | getattr(os, "O_DIRECTORY", 0) | getattr(os, "O_CLOEXEC", 0),
    )
    try:
        os.fsync(directory_fd)
    finally:
        os.close(directory_fd)

    return target
