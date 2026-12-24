"""Passphrase-unlocked key custody for the Termux sync journal.

This is a portable software KDF, NOT Android Keystore, StrongBox, or hardware
backed storage. The passphrase is supplied by the user at runtime and is never
persisted. Only random salts and version metadata are stored on disk.
"""
from __future__ import annotations

import base64
import json
import hashlib
import hmac
import os
from pathlib import Path
import re
import secrets
import threading

from cryptography.hazmat.primitives.kdf.scrypt import Scrypt


class TermuxPassphraseKeyring:
    FORMAT = "ORION-TERMUX-KEYRING"
    FORMAT_VERSION = 1
    SALT_BYTES = 16
    KEY_BYTES = 32
    SCRYPT_N = 1 << 14
    SCRYPT_R = 8
    SCRYPT_P = 1
    MAX_KEY_VERSIONS = 64
    MIN_PASSPHRASE_BYTES = 12

    def __init__(self, metadata_path):
        self.path = Path(metadata_path).expanduser().absolute()
        self._lock = threading.RLock()
        self._passphrase = None
        self._keys = {}
        self._metadata = None
        self._check_path()
        if self.path.exists():
            self._metadata = self._read_metadata()

    def _check_path(self):
        cursor = self.path
        while cursor != cursor.parent:
            if cursor.is_symlink():
                raise ValueError("Le chemin du trousseau contient un lien symbolique.")
            cursor = cursor.parent
        if self.path.exists():
            if self.path.is_symlink() or not self.path.is_file():
                raise ValueError("Le trousseau doit être un fichier régulier.")
            metadata = self.path.stat()
            if metadata.st_mode & 0o077:
                raise PermissionError("Le trousseau mémoire doit rester privé (mode 0600).")
            if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
                raise PermissionError("Le trousseau mémoire appartient à un autre utilisateur.")

    @staticmethod
    def _validate_passphrase(passphrase):
        if not isinstance(passphrase, (str, bytes, bytearray)):
            raise ValueError("Phrase secrète invalide.")
        raw = passphrase.encode("utf-8") if isinstance(passphrase, str) else bytes(passphrase)
        if len(raw) < TermuxPassphraseKeyring.MIN_PASSPHRASE_BYTES or len(raw) > 1024:
            raise ValueError("La phrase secrète doit contenir entre 12 et 1024 octets UTF-8.")
        return raw

    @classmethod
    def _derive(cls, passphrase, salt):
        return Scrypt(
            salt=salt, length=cls.KEY_BYTES, n=cls.SCRYPT_N,
            r=cls.SCRYPT_R, p=cls.SCRYPT_P,
        ).derive(passphrase)

    @classmethod
    def _canonical_metadata(cls, active, salts, verifiers):
        return {
            "format": cls.FORMAT,
            "version": cls.FORMAT_VERSION,
            "active_key_version": active,
            "scrypt": {"n": cls.SCRYPT_N, "r": cls.SCRYPT_R, "p": cls.SCRYPT_P},
            "salts": {
                str(version): base64.b64encode(salts[version]).decode("ascii")
                for version in sorted(salts)
            },
            "verifiers": {str(version): verifiers[version] for version in sorted(verifiers)},
        }

    def _read_metadata(self):
        self._check_path()
        raw = self.path.read_bytes()
        if not 1 <= len(raw) <= 16 * 1024:
            raise ValueError("Métadonnées de trousseau hors limites.")
        data = json.loads(raw.decode("utf-8"))
        expected = {"format", "version", "active_key_version", "scrypt", "salts", "verifiers"}
        if not isinstance(data, dict) or set(data) != expected:
            raise ValueError("Schéma de trousseau invalide.")
        if data["format"] != self.FORMAT or data["version"] != self.FORMAT_VERSION:
            raise ValueError("Version de trousseau inconnue.")
        if data["scrypt"] != {"n": self.SCRYPT_N, "r": self.SCRYPT_R, "p": self.SCRYPT_P}:
            raise ValueError("Paramètres KDF inattendus.")
        salts_data = data["salts"]
        if not isinstance(salts_data, dict) or not 1 <= len(salts_data) <= self.MAX_KEY_VERSIONS:
            raise ValueError("Inventaire de clés invalide.")
        salts = {}
        for label, encoded in salts_data.items():
            if not isinstance(label, str) or not re.fullmatch(r"[1-9][0-9]{0,2}", label):
                raise ValueError("Version de clé non canonique.")
            version = int(label)
            if version > self.MAX_KEY_VERSIONS or not isinstance(encoded, str):
                raise ValueError("Entrée de clé invalide.")
            salt = base64.b64decode(encoded, validate=True)
            if len(salt) != self.SALT_BYTES or base64.b64encode(salt).decode("ascii") != encoded:
                raise ValueError("Sel de clé invalide.")
            salts[version] = salt
        verifiers = data["verifiers"]
        if not isinstance(verifiers, dict) or set(verifiers) != {str(version) for version in salts}:
            raise ValueError("Vérificateurs de clé incohérents.")
        if any(not isinstance(v, str) or not re.fullmatch(r"[a-f0-9]{64}", v) for v in verifiers.values()):
            raise ValueError("Vérificateur de clé invalide.")
        active = data["active_key_version"]
        if type(active) is not int or active not in salts or sorted(salts) != list(range(1, max(salts) + 1)):
            raise ValueError("Version active ou historique incohérent.")
        return self._canonical_metadata(active, salts, {int(k): v for k, v in verifiers.items()})

    def _write_metadata(self, metadata, *, create=False):
        self._check_path()
        self.path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        os.chmod(self.path.parent, 0o700)
        self._check_path()
        payload = json.dumps(metadata, sort_keys=True, separators=(",", ":")).encode("utf-8")
        if len(payload) > 16 * 1024:
            raise ValueError("Métadonnées de trousseau trop volumineuses.")
        temp = self.path.with_name(self.path.name + ".tmp-" + secrets.token_hex(8))
        flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
        if hasattr(os, "O_NOFOLLOW"):
            flags |= os.O_NOFOLLOW
        fd = os.open(temp, flags, 0o600)
        try:
            with os.fdopen(fd, "wb") as stream:
                stream.write(payload)
                stream.flush()
                os.fsync(stream.fileno())
            self._check_path()
            if create and self.path.exists():
                raise FileExistsError("Le trousseau existe déjà.")
            os.replace(temp, self.path)
            # The temporary file was created with mode 0600; replacement keeps it.
            try:
                dir_fd = os.open(self.path.parent, os.O_RDONLY)
                try:
                    os.fsync(dir_fd)
                finally:
                    os.close(dir_fd)
            except OSError:
                pass
        finally:
            try:
                temp.unlink()
            except FileNotFoundError:
                pass

    @property
    def active_key_version(self):
        with self._lock:
            if self._metadata is None:
                raise RuntimeError("Trousseau non initialisé.")
            return self._metadata["active_key_version"]

    def initialize(self, passphrase):
        raw = self._validate_passphrase(passphrase)
        with self._lock:
            if self._metadata is not None or self.path.exists():
                raise FileExistsError("Un trousseau existe déjà.")
            salt = secrets.token_bytes(self.SALT_BYTES)
            key = self._derive(raw, salt)
            verifier = hmac.new(key, b"ORION-TERMUX-KEYRING-CHECK-V1", hashlib.sha256).hexdigest()
            metadata = self._canonical_metadata(1, {1: salt}, {1: verifier})
            self._write_metadata(metadata, create=True)
            self._metadata = metadata
            self._passphrase = bytearray(raw)
            self._keys = {1: bytearray(key)}
            return 1

    def unlock(self, passphrase):
        raw = self._validate_passphrase(passphrase)
        with self._lock:
            if self._metadata is None:
                self._metadata = self._read_metadata()
            salts = self._metadata["salts"]
            derived = {}
            try:
                for label, encoded in salts.items():
                    version = int(label)
                    key = self._derive(raw, base64.b64decode(encoded))
                    verifier = hmac.new(key, b"ORION-TERMUX-KEYRING-CHECK-V1", hashlib.sha256).hexdigest()
                    expected = self._metadata["verifiers"][label]
                    if not hmac.compare_digest(verifier, expected):
                        raise ValueError("Phrase secrète incorrecte.")
                    derived[version] = bytearray(key)
            except Exception:
                for key in derived.values():
                    key[:] = b"\x00" * len(key)
                raise
            self.lock()
            self._passphrase = bytearray(raw)
            self._keys = derived
            return self.active_key_version

    def resolve_key(self, version):
        with self._lock:
            if type(version) is not int or version <= 0:
                raise ValueError("Version de clé invalide.")
            if self._passphrase is None:
                raise RuntimeError("Trousseau verrouillé : déverrouillage requis.")
            key = self._keys.get(version)
            if key is None:
                raise KeyError("Version de clé inconnue.")
            return bytes(key)

    def rotate(self, passphrase=None):
        with self._lock:
            if self._metadata is None or self._passphrase is None:
                raise RuntimeError("Déverrouillage requis avant rotation.")
            if passphrase is not None and self._validate_passphrase(passphrase) != bytes(self._passphrase):
                raise ValueError("La phrase secrète fournie ne correspond pas à la session déverrouillée.")
            salts = {
                int(label): base64.b64decode(value)
                for label, value in self._metadata["salts"].items()
            }
            previous = self.active_key_version
            if previous >= self.MAX_KEY_VERSIONS:
                raise RuntimeError("Nombre maximal de versions de clé atteint.")
            next_version = previous + 1
            salt = secrets.token_bytes(self.SALT_BYTES)
            key = self._derive(bytes(self._passphrase), salt)
            salts[next_version] = salt
            verifiers = dict(self._metadata["verifiers"])
            verifiers[str(next_version)] = hmac.new(
                key, b"ORION-TERMUX-KEYRING-CHECK-V1", hashlib.sha256
            ).hexdigest()
            metadata = self._canonical_metadata(next_version, salts, {int(k): v for k, v in verifiers.items()})
            self._write_metadata(metadata)
            self._metadata = metadata
            self._keys[next_version] = bytearray(key)
            return next_version

    def lock(self):
        with self._lock:
            if self._passphrase is not None:
                self._passphrase[:] = b"\x00" * len(self._passphrase)
            for key in self._keys.values():
                key[:] = b"\x00" * len(key)
            self._passphrase = None
            self._keys.clear()
