"""Authenticated encryption at rest for portable ORION Termux memory.

The passphrase keyring is independent from the sync keyring. AES-256-GCM
protects each .ormem payload; a mixed plaintext/encrypted migration is
restartable. Plaintext backups are never created: pre-migration bytes are
backed up as authenticated ciphertext.
"""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import secrets
import stat
import struct
import tempfile
import time

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from orion_memory import DOMAINS, MAX_RECORD_BYTES, PortableMemoryRepository, decode_record
from orion_termux_keyring import TermuxPassphraseKeyring

MAGIC = b"ORION-MEM-ENC1"
NONCE_BYTES = 12
TAG_BYTES = 16
HEADER_BYTES = len(MAGIC) + 4 + NONCE_BYTES
MAX_ENVELOPE_BYTES = MAX_RECORD_BYTES + 64
ARCHIVE_MAGIC = b"ORION-MEM-ARC1"
MAX_ARCHIVE_BYTES = 32 * 1024 * 1024
MAX_ARCHIVE_ENVELOPE_BYTES = MAX_ARCHIVE_BYTES + 64
_AAD = b"ORION-TERMUX-MEMORY-RECORD-V1"
_ARCHIVE_AAD = b"ORION-TERMUX-MEMORY-ARCHIVE-V1"


class OrionMemoryEncryption:
    """Passphrase-derived, versioned AES-256-GCM record encryption."""

    def __init__(self, keyring_path: str | Path):
        self.keyring = TermuxPassphraseKeyring(keyring_path)

    @property
    def initialized(self) -> bool:
        return self.keyring.path.exists()

    @property
    def unlocked(self) -> bool:
        try:
            version = self.keyring.active_key_version
            self.keyring.resolve_key(version)
            return True
        except (RuntimeError, KeyError, ValueError):
            return False

    @property
    def active_key_version(self) -> int:
        version = self.keyring.active_key_version
        self.keyring.resolve_key(version)
        return version

    def initialize(self, passphrase: str) -> int:
        return self.keyring.initialize(passphrase)

    def unlock(self, passphrase: str) -> int:
        return self.keyring.unlock(passphrase)

    def lock(self) -> None:
        self.keyring.lock()

    def rotate(self) -> int:
        return self.keyring.rotate()

    def encrypt_blob(self, plaintext: bytes) -> bytes:
        if not self.unlocked:
            raise RuntimeError("Le trousseau mémoire est verrouillé.")
        if not isinstance(plaintext, bytes) or len(plaintext) > MAX_RECORD_BYTES:
            raise ValueError("Charge utile mémoire invalide ou trop volumineuse.")
        version = self.active_key_version
        nonce = secrets.token_bytes(NONCE_BYTES)
        header = MAGIC + struct.pack(">I", version) + nonce
        ciphertext = AESGCM(self.keyring.resolve_key(version)).encrypt(
            nonce, plaintext, _AAD + header[:len(MAGIC) + 4]
        )
        envelope = header + ciphertext
        if len(envelope) > MAX_ENVELOPE_BYTES:
            raise ValueError("Enveloppe mémoire trop volumineuse.")
        return envelope

    def decrypt_blob(self, envelope: bytes) -> bytes:
        if not self.unlocked:
            raise RuntimeError("Le trousseau mémoire est verrouillé.")
        if not isinstance(envelope, bytes) or not (
            HEADER_BYTES + TAG_BYTES <= len(envelope) <= MAX_ENVELOPE_BYTES
        ):
            raise ValueError("Enveloppe mémoire chiffrée invalide.")
        if not envelope.startswith(MAGIC):
            raise ValueError("Format de mémoire chiffrée inconnu.")
        version = struct.unpack_from(">I", envelope, len(MAGIC))[0]
        if version <= 0:
            raise ValueError("Version de clé mémoire invalide.")
        nonce = envelope[len(MAGIC) + 4:HEADER_BYTES]
        header = envelope[:len(MAGIC) + 4]
        try:
            return AESGCM(self.keyring.resolve_key(version)).decrypt(
                nonce, envelope[HEADER_BYTES:], _AAD + header
            )
        except Exception as exc:
            raise ValueError("Authentification mémoire refusée (clé incorrecte ou données altérées).") from exc

    def encrypt_archive_blob(self, plaintext: bytes) -> bytes:
        """Encrypt a bounded legacy JSON/SQLite backup with a distinct AEAD domain."""
        if not self.unlocked:
            raise RuntimeError("Le trousseau mémoire est verrouillé.")
        if not isinstance(plaintext, bytes) or len(plaintext) > MAX_ARCHIVE_BYTES:
            raise ValueError("Archive legacy invalide ou trop volumineuse.")
        version = self.active_key_version
        nonce = secrets.token_bytes(NONCE_BYTES)
        header = ARCHIVE_MAGIC + struct.pack(">I", version) + nonce
        ciphertext = AESGCM(self.keyring.resolve_key(version)).encrypt(
            nonce, plaintext, _ARCHIVE_AAD + header[:len(ARCHIVE_MAGIC) + 4]
        )
        envelope = header + ciphertext
        if len(envelope) > MAX_ARCHIVE_ENVELOPE_BYTES:
            raise ValueError("Archive chiffrée hors limites.")
        return envelope

    def decrypt_archive_blob(self, envelope: bytes) -> bytes:
        if not self.unlocked:
            raise RuntimeError("Le trousseau mémoire est verrouillé.")
        archive_header = len(ARCHIVE_MAGIC) + 4 + NONCE_BYTES
        if not isinstance(envelope, bytes) or not (
            archive_header + TAG_BYTES <= len(envelope) <= MAX_ARCHIVE_ENVELOPE_BYTES
        ) or not envelope.startswith(ARCHIVE_MAGIC):
            raise ValueError("Archive chiffrée invalide.")
        version = struct.unpack_from(">I", envelope, len(ARCHIVE_MAGIC))[0]
        nonce = envelope[len(ARCHIVE_MAGIC) + 4:archive_header]
        header = envelope[:len(ARCHIVE_MAGIC) + 4]
        try:
            return AESGCM(self.keyring.resolve_key(version)).decrypt(
                nonce, envelope[archive_header:], _ARCHIVE_AAD + header
            )
        except Exception as exc:
            raise ValueError("Authentification de l'archive refusée.") from exc

    def decrypt_record(self, stored: bytes) -> bytes:
        # During a restartable migration, already-encrypted and legacy records
        # may coexist. Callers can inspect the count before declaring migration complete.
        if stored.startswith(MAGIC):
            return self.decrypt_blob(stored)
        return stored

    def encrypt_record(self, raw: bytes) -> bytes:
        return self.encrypt_blob(raw)

    def repository(self, root: str | Path) -> PortableMemoryRepository:
        if not self.unlocked:
            raise RuntimeError("Déverrouillez le trousseau mémoire avant d'ouvrir le dépôt.")
        return PortableMemoryRepository(
            root, encrypt_record=self.encrypt_record, decrypt_record=self.decrypt_record
        )

    @staticmethod
    def _atomic_private_write(path: Path, payload: bytes) -> None:
        path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        os.chmod(path.parent, 0o700)
        fd, temporary = tempfile.mkstemp(prefix=".orion-migrate-", suffix=".tmp", dir=path.parent)
        try:
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "wb") as stream:
                stream.write(payload)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, path)
            directory_fd = os.open(path.parent, os.O_RDONLY)
            try:
                os.fsync(directory_fd)
            finally:
                os.close(directory_fd)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)

    def migrate_plaintext_records(self, repository: PortableMemoryRepository) -> dict:
        """Restartably encrypt all existing records; preserve encrypted recovery copies."""
        if not self.unlocked:
            raise RuntimeError("Déverrouillez le trousseau mémoire avant la migration.")
        root = repository.root.resolve(strict=True)
        backups_directory = root / "backups"
        if backups_directory.exists() and (backups_directory.is_symlink() or not backups_directory.is_dir()):
            raise ValueError("Répertoire de sauvegardes non sûr.")
        backups_directory.mkdir(mode=0o700, exist_ok=True)
        os.chmod(backups_directory, 0o700)
        backup_root = backups_directory / ("memory-pre-encryption-" + secrets.token_hex(8))
        backup_root.mkdir(exist_ok=False, mode=0o700)
        os.chmod(backup_root, 0o700)
        migrated = 0
        already_encrypted = 0
        self._atomic_private_write(
            backup_root / "manifest.json",
            json.dumps({
                "format": "ORION-MEMORY-ENCRYPTION-MIGRATION",
                "version": 1, "state": "in_progress",
                "created_at_ms": int(time.time() * 1000),
                "migrated": 0, "already_encrypted": 0,
                "backup_directory": str(backup_root.relative_to(root)),
                "backup_encrypted": True,
            }, sort_keys=True).encode("utf-8")
        )
        with repository._locked():
            for domain in DOMAINS:
                area, subdir = DOMAINS[domain]
                directory = root / "data" / area / subdir
                if not directory.exists():
                    continue
                if directory.is_symlink() or not directory.is_dir():
                    raise ValueError("Répertoire mémoire non sûr.")
                for path in sorted(directory.glob("*.ormem")):
                    if path.is_symlink() or not path.is_file():
                        raise ValueError("Fichier mémoire non régulier refusé.")
                    if path.stat().st_size > MAX_ENVELOPE_BYTES:
                        raise ValueError("Fichier mémoire hors limites.")
                    raw = path.read_bytes()
                    if raw.startswith(MAGIC):
                        decode_record(self.decrypt_blob(raw))
                        already_encrypted += 1
                        continue
                    record = decode_record(raw)
                    if record.domain != domain or path.name != record.id + ".ormem":
                        raise ValueError("Identité du fichier mémoire incohérente.")
                    relative = path.relative_to(root)
                    backup = backup_root / (str(relative) + ".backup.enc")
                    backup.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
                    # The recovery copy is encrypted too; no plaintext backup is left behind.
                    self._atomic_private_write(backup, self.encrypt_blob(raw))
                    encrypted = self.encrypt_blob(raw)
                    self._atomic_private_write(path, encrypted)
                    migrated += 1
        manifest = {
            "format": "ORION-MEMORY-ENCRYPTION-MIGRATION",
            "version": 1,
            "created_at_ms": int(time.time() * 1000),
            "migrated": migrated,
            "already_encrypted": already_encrypted,
            "backup_directory": str(backup_root.relative_to(root)),
            "backup_encrypted": True,
            "state": "complete",
        }
        self._atomic_private_write(
            backup_root / "manifest.json",
            json.dumps(manifest, ensure_ascii=False, sort_keys=True).encode("utf-8")
        )
        return manifest

    @staticmethod
    def _legacy_snapshot(source: Path, relative: Path, backup_root: Path) -> bytes:
        """Take a transactionally consistent SQLite snapshot, including committed WAL pages."""
        if relative != Path("data/knowledge/orion_knowledge.db"):
            return source.read_bytes()
        import sqlite3
        for suffix in ("-wal", "-shm"):
            sidecar = Path(str(source) + suffix)
            if sidecar.exists() and (sidecar.is_symlink() or not sidecar.is_file()):
                raise ValueError("Fichier auxiliaire SQLite non sûr.")
        fd, temporary_name = tempfile.mkstemp(
            prefix=".orion-sqlite-snapshot-", suffix=".db", dir=backup_root
        )
        os.close(fd)
        temporary = Path(temporary_name)
        source_connection = destination_connection = None
        try:
            source_connection = sqlite3.connect(source.as_uri() + "?mode=ro", uri=True, timeout=10)
            destination_connection = sqlite3.connect(str(temporary), timeout=10)
            source_connection.backup(destination_connection)
            destination_connection.close()
            destination_connection = None
            os.chmod(temporary, 0o600)
            snapshot = temporary.read_bytes()
            if len(snapshot) > MAX_ARCHIVE_BYTES:
                raise ValueError("Instantané SQLite legacy trop volumineux.")
            return snapshot
        finally:
            if destination_connection is not None:
                destination_connection.close()
            if source_connection is not None:
                source_connection.close()
            try:
                temporary.unlink()
            except FileNotFoundError:
                pass

    def create_backup(self, repository: PortableMemoryRepository) -> dict:
        """Create a private, ciphertext-only snapshot of all portable memory records."""
        root = repository.root.resolve(strict=True)
        backups_directory = root / "backups"
        if backups_directory.exists() and (backups_directory.is_symlink() or not backups_directory.is_dir()):
            raise ValueError("Répertoire de sauvegardes non sûr.")
        backups_directory.mkdir(mode=0o700, exist_ok=True)
        os.chmod(backups_directory, 0o700)
        backup_root = backups_directory / ("memory-backup-" + str(int(time.time() * 1000)) + "-" + secrets.token_hex(4))
        backup_root.mkdir(exist_ok=False, mode=0o700)
        os.chmod(backup_root, 0o700)
        count = 0
        legacy_files = []
        self._atomic_private_write(
            backup_root / "manifest.json",
            json.dumps({
                "format": "ORION-MEMORY-BACKUP", "version": 1,
                "state": "in_progress", "created_at_ms": int(time.time() * 1000),
                "records": 0, "encrypted": True,
            }, sort_keys=True).encode("utf-8")
        )
        with repository._locked():
            for domain in DOMAINS:
                area, subdir = DOMAINS[domain]
                directory = root / "data" / area / subdir
                if not directory.exists():
                    continue
                if directory.is_symlink() or not directory.is_dir():
                    raise ValueError("Répertoire mémoire non sûr.")
                for path in sorted(directory.glob("*.ormem")):
                    if path.is_symlink() or not path.is_file():
                        raise ValueError("Fichier mémoire non régulier refusé.")
                    if path.stat().st_size > MAX_ENVELOPE_BYTES:
                        raise ValueError("Enregistrement mémoire hors limites.")
                    stored = path.read_bytes()
                    raw = self.decrypt_record(stored)
                    record = decode_record(raw)
                    if record.domain != domain or path.name != record.id + ".ormem":
                        raise ValueError("Identité du fichier mémoire incohérente.")
                    relative = path.relative_to(root)
                    backup = backup_root / (str(relative) + ".backup.enc")
                    self._atomic_private_write(backup, self.encrypt_blob(raw))
                    count += 1
            # Include read-only legacy sources in encrypted form as well. Their originals
            # remain untouched and are separately reported as plaintext until migrated.
            for relative in (
                Path("data/memory.json"),
                Path("data/history.json"),
                Path("data/knowledge/orion_knowledge.db"),
            ):
                source = root / relative
                if not source.exists() and not source.is_symlink():
                    continue
                if source.is_symlink() or not source.is_file() or source.stat().st_size > MAX_ARCHIVE_BYTES:
                    raise ValueError("Source legacy non sûre ou trop volumineuse.")
                raw_legacy = self._legacy_snapshot(source, relative, backup_root)
                backup = backup_root / (str(relative) + ".legacy.enc")
                self._atomic_private_write(backup, self.encrypt_archive_blob(raw_legacy))
                legacy_files.append(str(relative))

        manifest = {
            "format": "ORION-MEMORY-BACKUP",
            "version": 1,
            "created_at_ms": int(time.time() * 1000),
            "records": count,
            "legacy_sources": legacy_files,
            "encrypted": True,
            "state": "complete",
        }
        self._atomic_private_write(
            backup_root / "manifest.json",
            json.dumps(manifest, ensure_ascii=False, sort_keys=True).encode("utf-8")
        )
        return {
            "backup_directory": str(backup_root.relative_to(root)),
            "records": count,
            "legacy_sources": legacy_files,
            "encrypted": True,
        }

    def restore_backup(self, repository: PortableMemoryRepository, backup_directory: str | Path) -> dict:
        """Restore missing records only; conflicting existing records are never overwritten."""
        if not self.unlocked:
            raise RuntimeError("Déverrouillez le trousseau mémoire avant restauration.")
        root = repository.root.resolve(strict=True)
        supplied = Path(backup_directory)
        if supplied.is_absolute() or any(part in {"", ".", ".."} for part in supplied.parts):
            raise ValueError("Chemin de sauvegarde invalide.")
        candidate = root / supplied
        cursor = root
        for component in supplied.parts:
            cursor = cursor / component
            if cursor.is_symlink():
                raise ValueError("Lien symbolique dans le chemin de sauvegarde refusé.")
            if not cursor.exists():
                raise FileNotFoundError("Sauvegarde introuvable.")
        backups_candidate = root / "backups"
        if backups_candidate.is_symlink() or not backups_candidate.is_dir():
            raise ValueError("Répertoire de sauvegardes non sûr.")
        backup_root = candidate.resolve(strict=True)
        backups_root = backups_candidate.resolve(strict=True)
        if not backup_root.is_relative_to(backups_root) or not backup_root.is_dir():
            raise ValueError("Sauvegarde hors de la zone autorisée.")
        manifest_path = backup_root / "manifest.json"
        if manifest_path.is_symlink() or not manifest_path.is_file() or manifest_path.stat().st_size > 4096:
            raise ValueError("Manifeste de sauvegarde absent ou non sûr.")
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        if not isinstance(manifest, dict):
            raise ValueError("Manifeste de sauvegarde invalide.")
        encrypted_manifest = (
            manifest.get("backup_encrypted") is True or manifest.get("encrypted") is True
        )
        if (manifest.get("format") not in {
                "ORION-MEMORY-BACKUP", "ORION-MEMORY-ENCRYPTION-MIGRATION"
            } or manifest.get("version") != 1 or not encrypted_manifest
                or manifest.get("state") != "complete"):
            raise ValueError("Sauvegarde incomplète, format inconnu ou chiffrement non reconnu.")
        restored = skipped = conflicts = 0
        with repository._locked():
            for backup in sorted(backup_root.rglob("*.backup.enc")):
                if backup.is_symlink() or not backup.is_file() or backup.stat().st_size > MAX_ENVELOPE_BYTES:
                    raise ValueError("Fichier de sauvegarde non régulier ou hors limites.")
                relative_text = str(backup.relative_to(backup_root))
                relative = Path(relative_text[:-len(".backup.enc")])
                if len(relative.parts) != 4 or relative.parts[0] != "data" or not relative.parts[3].endswith(".ormem"):
                    raise ValueError("Chemin d'enregistrement de sauvegarde invalide.")
                area, subdir = relative.parts[1], relative.parts[2]
                matching_domains = [name for name, location in DOMAINS.items() if location == (area, subdir)]
                if len(matching_domains) != 1:
                    raise ValueError("Domaine de sauvegarde inconnu.")
                domain = matching_domains[0]
                raw = self.decrypt_blob(backup.read_bytes())
                record = decode_record(raw)
                if record.domain != domain or relative.parts[3] != record.id + ".ormem":
                    raise ValueError("Identité du contenu sauvegardé incohérente.")
                target = root / relative
                if target.is_symlink():
                    raise ValueError("Destination mémoire symbolique refusée.")
                if target.exists():
                    existing = repository._read(target, domain, record.id)
                    if existing == record:
                        skipped += 1
                    else:
                        conflicts += 1
                    continue
                self._atomic_private_write(target, self.encrypt_blob(raw))
                restored += 1
            legacy_restored = legacy_skipped = legacy_conflicts = 0
            allowed_legacy = {
                Path("data/memory.json"),
                Path("data/history.json"),
                Path("data/knowledge/orion_knowledge.db"),
            }
            for backup in sorted(backup_root.rglob("*.legacy.enc")):
                if backup.is_symlink() or not backup.is_file() or backup.stat().st_size > MAX_ARCHIVE_ENVELOPE_BYTES:
                    raise ValueError("Archive legacy non régulière ou hors limites.")
                relative_text = str(backup.relative_to(backup_root))
                relative = Path(relative_text[:-len(".legacy.enc")])
                if relative not in allowed_legacy:
                    raise ValueError("Chemin d'archive legacy non autorisé.")
                raw_legacy = self.decrypt_archive_blob(backup.read_bytes())
                target = root / relative
                if target.is_symlink():
                    raise ValueError("Destination legacy symbolique refusée.")
                if target.exists():
                    if not target.is_file():
                        raise ValueError("Destination legacy non sûre.")
                    if target.read_bytes() == raw_legacy:
                        legacy_skipped += 1
                    else:
                        legacy_conflicts += 1
                    continue
                self._atomic_private_write(target, raw_legacy)
                legacy_restored += 1
        return {
            "restored": restored,
            "already_present": skipped,
            "conflicts": conflicts,
            "legacy_restored": legacy_restored,
            "legacy_already_present": legacy_skipped,
            "legacy_conflicts": legacy_conflicts,
        }

    def rotate_and_reencrypt(self, repository: PortableMemoryRepository) -> dict:
        """Rotate the active key, then re-encrypt every record with recoverable rollback."""
        if not self.unlocked:
            raise RuntimeError("Déverrouillez le trousseau mémoire avant rotation.")
        recovery = self.create_backup(repository)
        new_version = self.rotate()
        rewritten = 0
        root = repository.root.resolve(strict=True)
        with repository._locked():
            for domain in DOMAINS:
                area, subdir = DOMAINS[domain]
                directory = root / "data" / area / subdir
                if not directory.exists():
                    continue
                if directory.is_symlink() or not directory.is_dir():
                    raise ValueError("Répertoire mémoire non sûr.")
                if directory.is_symlink() or not directory.is_dir():
                    raise ValueError("Répertoire mémoire non sûr pendant la rotation.")
                for path in sorted(directory.glob("*.ormem")):
                    if path.is_symlink() or not path.is_file():
                        raise ValueError("Fichier mémoire non régulier pendant la rotation.")
                    if path.stat().st_size > MAX_ENVELOPE_BYTES:
                        raise ValueError("Enregistrement mémoire hors limites.")
                    raw = self.decrypt_record(path.read_bytes())
                    record = decode_record(raw)
                    if record.domain != domain or path.name != record.id + ".ormem":
                        raise ValueError("Identité mémoire incohérente pendant la rotation.")
                    self._atomic_private_write(path, self.encrypt_blob(raw))
                    rewritten += 1
        return {
            "key_version": new_version,
            "records_reencrypted": rewritten,
            "backup_directory": recovery["backup_directory"],
            "backup_encrypted": True,
        }

    def encryption_report(self, repository: PortableMemoryRepository) -> dict:
        plaintext = 0
        encrypted = 0
        invalid = 0
        for domain in DOMAINS:
            area, subdir = DOMAINS[domain]
            directory = repository.root / "data" / area / subdir
            if not directory.exists():
                continue
            if directory.is_symlink() or not directory.is_dir():
                invalid += 1
                continue
            for path in directory.glob("*.ormem"):
                try:
                    flags = os.O_RDONLY | getattr(os, "O_CLOEXEC", 0) | getattr(os, "O_NOFOLLOW", 0)
                    fd = os.open(path, flags)
                    try:
                        metadata = os.fstat(fd)
                        if not stat.S_ISREG(metadata.st_mode) or metadata.st_size > MAX_ENVELOPE_BYTES:
                            raise ValueError("unsafe or oversized")
                        chunks = []
                        total = 0
                        while True:
                            block = os.read(fd, min(16 * 1024, MAX_ENVELOPE_BYTES + 1 - total))
                            if not block:
                                break
                            chunks.append(block)
                            total += len(block)
                            if total > MAX_ENVELOPE_BYTES:
                                raise ValueError("oversized")
                        if total != metadata.st_size:
                            raise ValueError("record changed while reading")
                        raw = b"".join(chunks)
                    finally:
                        os.close(fd)
                    if raw.startswith(MAGIC):
                        decode_record(self.decrypt_blob(raw))
                        encrypted += 1
                    else:
                        decode_record(raw)
                        plaintext += 1
                except Exception:
                    invalid += 1
        legacy_plaintext_sources = []
        for relative in (
            Path("data/memory.json"),
            Path("data/history.json"),
            Path("data/knowledge/orion_knowledge.db"),
        ):
            candidate = repository.root / relative
            if candidate.exists() or candidate.is_symlink():
                if candidate.is_symlink() or not candidate.is_file():
                    invalid += 1
                    legacy_plaintext_sources.append(str(relative) + " (non sûr)")
                elif candidate.stat().st_size > 0:
                    legacy_plaintext_sources.append(str(relative))
        return {
            "encrypted_records": encrypted,
            "plaintext_records": plaintext,
            "invalid_records": invalid,
            "legacy_plaintext_sources": legacy_plaintext_sources,
            "fully_encrypted": plaintext == 0 and invalid == 0 and not legacy_plaintext_sources,
            "active_key_version": self.active_key_version,
        }
