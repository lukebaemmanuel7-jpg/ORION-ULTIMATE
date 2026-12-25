"""Explicit provisioning of the local Termux federation HTTPS identity.

This module only creates certificate material. It never enables the federation
policy, starts a listener, exports a private key, or provisions Android trust.
"""
from __future__ import annotations

import hashlib
import os
import ssl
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
    root = root.resolve(strict=True)
    security = root / "data" / "security" / "federation"
    current = root
    for part in ("data", "security", "federation"):
        current = current / part
        if current.exists() and current.is_symlink():
            raise PermissionError("Un composant du dossier TLS est un lien symbolique.")
        current.mkdir(mode=0o700, exist_ok=True)
        if not current.is_dir():
            raise NotADirectoryError("Le dossier TLS doit être un répertoire.")
    os.chmod(security, 0o700)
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


def provision_local_tls_identity(
    data_root: str | os.PathLike[str],
) -> dict[str, str]:
    """Create a localhost-only P-256 self-signed server certificate once.

    Existing files, including symlinks, are never overwritten. The private key
    is mode 0600; the public certificate is mode 0644. Return only public paths
    and the SHA-256 certificate pin needed for a separately authenticated
    Android pairing ceremony.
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
    try:
        # Hard-link publication is atomic and refuses to replace any existing path.
        os.link(temp_key, key_path, follow_symlinks=False)
        key_created = True
        os.link(temp_cert, cert_path, follow_symlinks=False)
        directory_fd = os.open(directory, os.O_RDONLY)
        try:
            os.fsync(directory_fd)
        finally:
            os.close(directory_fd)
    except Exception:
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
        "valid_until_utc": certificate.not_valid_after_utc.isoformat(),
    }


def load_local_tls_server_context(data_root: str | os.PathLike[str]) -> ssl.SSLContext:
    """Load the provisioned localhost certificate for the explicit listener."""
    directory = _safe_directory(data_root)
    cert_path = directory / CERTIFICATE_RELATIVE_PATH.name
    key_path = directory / PRIVATE_KEY_RELATIVE_PATH.name
    for path in (cert_path, key_path):
        if path.is_symlink() or not path.is_file():
            raise FileNotFoundError("Identité TLS locale absente ou non sûre.")
    if key_path.stat().st_mode & 0o077:
        raise PermissionError("La clé privée TLS doit être strictement en mode 0600.")
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(str(cert_path), str(key_path))
    return context
