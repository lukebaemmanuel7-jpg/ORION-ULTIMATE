"""Explicit provisioning of the local Termux federation HTTPS identity.

This module only creates certificate material. It never enables the federation
policy, starts a listener, exports a private key, or provisions Android trust.
"""
from __future__ import annotations

import hashlib
import os
import shutil
import ssl
import stat
import tempfile
from datetime import datetime, timedelta, timezone
from pathlib import Path
import ipaddress

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID


CERTIFICATE_RELATIVE_PATH = Path("data/security/federation/revocation-server-cert.pem")
PRIVATE_KEY_RELATIVE_PATH = Path("data/security/federation/revocation-server-key.pem")
CERTIFICATE_VALIDITY_DAYS = 90


def _safe_directory(data_root: str | os.PathLike[str]) -> Path:
    root = Path(data_root).expanduser()
    if root.is_symlink():
        raise PermissionError("La racine de données ORION ne peut pas être un lien symbolique.")
    root.mkdir(parents=True, exist_ok=True, mode=0o700)
    root_info = root.lstat()
    if not stat.S_ISDIR(root_info.st_mode):
        raise PermissionError("La racine de données ORION doit être un répertoire réel.")
    if hasattr(os, "getuid") and root_info.st_uid != os.getuid():
        raise PermissionError("La racine de données ORION doit appartenir à l'utilisateur courant.")
    if root_info.st_mode & 0o077:
        raise PermissionError("La racine de données ORION ne doit pas être modifiable par groupe/autrui.")
    root = root.resolve(strict=True)
    security = root / "data" / "security" / "federation"
    current = root
    for part in ("data", "security", "federation"):
        current = current / part
        try:
            info = current.lstat()
        except FileNotFoundError:
            current.mkdir(mode=0o700)
            info = current.lstat()
        if not stat.S_ISDIR(info.st_mode):
            raise PermissionError("Un composant du dossier TLS est un lien symbolique ou n'est pas un répertoire.")
        if hasattr(os, "getuid") and info.st_uid != os.getuid():
            raise PermissionError("Chaque répertoire TLS doit appartenir à l'utilisateur courant.")
        # Every directory in the trust path must remain private.
        if info.st_mode & 0o077:
            raise PermissionError("Permissions trop ouvertes sur un répertoire du chemin TLS.")
    return security


def _write_temp(directory: Path, payload: bytes, mode: int) -> Path:
    fd, name = tempfile.mkstemp(prefix=".orion-tls-", dir=directory)
    path = Path(name)
    try:
        os.fchmod(fd, mode)
        with os.fdopen(fd, "wb", closefd=True) as stream:
            stream.write(payload)
            stream.flush()
            os.fsync(stream.fileno())
    except Exception:
        try:
            os.close(fd)
        except OSError:
            pass
        path.unlink(missing_ok=True)
        raise
    return path



def _publish_exclusive(source: Path, destination: Path, mode: int) -> None:
    """Publish a prepared file without replacing any existing destination.

    O_EXCL provides an atomic no-clobber reservation on Android/Termux too,
    where os.link() may be unavailable. A crash during copying can leave an
    incomplete destination, but provisioning then fails closed rather than
    silently replacing or trusting it.
    """
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
    flags |= getattr(os, "O_NOFOLLOW", 0)
    fd = os.open(destination, flags, mode)
    try:
        os.fchmod(fd, mode)
        with os.fdopen(fd, "wb", closefd=True) as output, source.open("rb") as input_stream:
            shutil.copyfileobj(input_stream, output, length=64 * 1024)
            output.flush()
            os.fsync(output.fileno())
    except Exception:
        try:
            os.close(fd)
        except OSError:
            pass
        destination.unlink(missing_ok=True)
        raise


def provision_local_tls_identity(
    data_root: str | os.PathLike[str],
) -> dict[str, str]:
    """Create a localhost-only P-256 self-signed server certificate once.

    Existing files, including symlinks, are never overwritten. The private key
    is mode 0600; the public certificate is mode 0644. Return only public paths
    and the SHA-256 certificate pin needed for a separately authenticated
    Android pairing ceremony; never return key material.
    """
    directory = _safe_directory(data_root)
    cert_path = directory / CERTIFICATE_RELATIVE_PATH.name
    key_path = directory / PRIVATE_KEY_RELATIVE_PATH.name
    if cert_path.exists() or cert_path.is_symlink() or key_path.exists() or key_path.is_symlink():
        raise FileExistsError("Une identité TLS existe déjà; aucune rotation implicite n'est autorisée.")

    key = ec.generate_private_key(ec.SECP256R1())
    now = datetime.now(timezone.utc)
    subject = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "ORION Termux localhost")])
    certificate = (
        x509.CertificateBuilder()
        .subject_name(subject)
        .issuer_name(subject)
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - timedelta(minutes=1))
        .not_valid_after(now + timedelta(days=CERTIFICATE_VALIDITY_DAYS))
        .add_extension(x509.SubjectAlternativeName([
            x509.DNSName("localhost"),
            x509.IPAddress(ipaddress.ip_address("127.0.0.1")),
            x509.IPAddress(ipaddress.ip_address("::1")),
        ]), critical=False)
        .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
        .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
        .add_extension(x509.KeyUsage(
            digital_signature=True, content_commitment=False, key_encipherment=False,
            data_encipherment=False, key_agreement=False, key_cert_sign=False,
            crl_sign=False, encipher_only=None, decipher_only=None,
        ), critical=True)
        .sign(key, hashes.SHA256())
    )
    key_bytes = key.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    )
    cert_bytes = certificate.public_bytes(serialization.Encoding.PEM)
    temp_key = _write_temp(directory, key_bytes, 0o600)
    temp_cert = _write_temp(directory, cert_bytes, 0o644)
    key_created = False
    cert_created = False
    try:
        # Exclusive creation refuses existing paths without relying on os.link(),
        # which is not exposed by every Android/Termux Python build.
        _publish_exclusive(temp_key, key_path, 0o600)
        key_created = True
        _publish_exclusive(temp_cert, cert_path, 0o644)
        cert_created = True
        directory_fd = os.open(directory, os.O_RDONLY | getattr(os, "O_DIRECTORY", 0))
        try:
            os.fsync(directory_fd)
        finally:
            os.close(directory_fd)
    except Exception:
        if cert_created:
            cert_path.unlink(missing_ok=True)
        if key_created:
            key_path.unlink(missing_ok=True)
        raise
    finally:
        temp_key.unlink(missing_ok=True)
        temp_cert.unlink(missing_ok=True)

    fingerprint = hashlib.sha256(certificate.public_bytes(serialization.Encoding.DER)).hexdigest()
    return {
        "certificate_path": str(cert_path),
        "private_key_path": str(key_path),
        "certificate_sha256": fingerprint,
        "valid_until_utc": certificate.not_valid_after.replace(tzinfo=timezone.utc).isoformat(),
    }


def read_local_tls_identity_summary(data_root: str | os.PathLike[str]) -> dict[str, str]:
    """Return public certificate pin metadata after validating the local identity pair."""
    load_local_tls_server_context(data_root)
    directory = _safe_directory(data_root)
    cert_path = directory / CERTIFICATE_RELATIVE_PATH.name
    raw = cert_path.read_bytes()
    certificate = x509.load_pem_x509_certificate(raw)
    now = datetime.now(timezone.utc)
    not_before = certificate.not_valid_before.replace(tzinfo=timezone.utc)
    not_after = certificate.not_valid_after.replace(tzinfo=timezone.utc)
    if not_before > now or not_after <= now:
        raise PermissionError("Le certificat TLS local est expiré ou pas encore valide.")
    public_key = certificate.public_key()
    if not isinstance(public_key, ec.EllipticCurvePublicKey) or not isinstance(public_key.curve, ec.SECP256R1):
        raise PermissionError("Le certificat TLS local doit utiliser ECDSA P-256.")
    san = certificate.extensions.get_extension_for_class(x509.SubjectAlternativeName).value
    if (set(san.get_values_for_type(x509.DNSName)) != {"localhost"}
            or {str(value) for value in san.get_values_for_type(x509.IPAddress)} != {"127.0.0.1", "::1"}):
        raise PermissionError("Les noms du certificat TLS ne correspondent pas au service loopback.")
    eku = certificate.extensions.get_extension_for_class(x509.ExtendedKeyUsage).value
    if ExtendedKeyUsageOID.SERVER_AUTH not in eku:
        raise PermissionError("Le certificat TLS n'est pas destiné à l'authentification serveur.")
    return {
        "certificate_sha256": certificate.fingerprint(hashes.SHA256()).hex(),
        "valid_until_utc": not_after.isoformat(),
    }


def load_local_tls_server_context(data_root: str | os.PathLike[str]) -> ssl.SSLContext:
    """Load the provisioned localhost certificate for the explicit listener."""
    directory = _safe_directory(data_root)
    cert_path = directory / CERTIFICATE_RELATIVE_PATH.name
    key_path = directory / PRIVATE_KEY_RELATIVE_PATH.name
    for path in (cert_path, key_path):
        try:
            metadata = path.lstat()
        except FileNotFoundError as exc:
            raise FileNotFoundError("Identité TLS locale absente ou non sûre.") from exc
        if not stat.S_ISREG(metadata.st_mode):
            raise PermissionError("Les fichiers TLS doivent être des fichiers réguliers, sans lien symbolique.")
        if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
            raise PermissionError("Les fichiers TLS doivent appartenir à l'utilisateur courant.")
    key_mode = key_path.lstat().st_mode & 0o777
    if key_mode != 0o600:
        raise PermissionError("La clé privée TLS doit être strictement en mode 0600.")
    if cert_path.lstat().st_mode & 0o022:
        raise PermissionError("Le certificat TLS ne doit pas être modifiable par groupe/autrui.")
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(str(cert_path), str(key_path))
    return context
