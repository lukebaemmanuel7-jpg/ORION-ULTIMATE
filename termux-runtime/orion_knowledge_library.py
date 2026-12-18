"""Portable local knowledge library and isolated private vault for ORION.

Knowledge files are stored as ordinary files with provenance manifests so they
can be exported independently of Qwen. Private documents are accepted only
through an injected authenticated-encryption adapter; plaintext is never
written by this module.
"""
from __future__ import annotations

import hashlib
import json
import os
import re
import stat
import tempfile
import zipfile
from pathlib import Path, PurePosixPath
from typing import Callable

MAX_KNOWLEDGE_FILE_BYTES = 128 * 1024 * 1024
ALLOWED_KNOWLEDGE_SUFFIXES = {
    ".pdf", ".txt", ".md", ".markdown", ".docx", ".odt", ".csv", ".xlsx",
    ".xls", ".json", ".html", ".htm", ".epub", ".rtf",
}
CATEGORIES = {
    "books": "KNOWLEDGE/Books",
    "dictionaries": "KNOWLEDGE/Dictionaries",
    "research": "KNOWLEDGE/Research",
    "calculations": "KNOWLEDGE/Calculations",
    "documents": "KNOWLEDGE/Documents",
    "french": "KNOWLEDGE/Languages/French",
    "science": "KNOWLEDGE/Science",
    "electronics": "KNOWLEDGE/Electronics",
    "telecommunications": "KNOWLEDGE/Telecommunications",
    "computer_science": "KNOWLEDGE/Computer_Science",
}
PRIVATE_DIRS = (
    "PRIVATE/Profile", "PRIVATE/Preferences", "PRIVATE/Schedule",
    "PRIVATE/Goals", "PRIVATE/Projects", "PRIVATE/Documents",
    "PRIVATE/Secrets", "PRIVATE/Communication_Profile",
)
EXPORT_DIRS = ("EXPORTS/Knowledge", "EXPORTS/Private")
PRIVATE_CATEGORY_DIRS = {
    "Profile", "Preferences", "Schedule", "Goals", "Projects",
    "Documents", "Secrets", "Communication_Profile",
}


def _safe_component(value: str) -> str:
    clean = re.sub(r"[^\w .()-]", "_", str(value), flags=re.UNICODE).strip(" .")
    clean = re.sub(r"\s+", " ", clean)[:120]
    if not clean or clean in {".", ".."}:
        raise ValueError("Nom de fichier invalide.")
    return clean


class OrionKnowledgeLibrary:
    """Creates a portable, bounded library under <data_root>/data/library."""

    def __init__(self, data_root: str | os.PathLike[str]):
        self.data_root = Path(data_root).expanduser()
        if self.data_root.exists() and self.data_root.is_symlink():
            raise ValueError("La racine ORION ne peut pas être un lien symbolique.")
        self.data_root.mkdir(parents=True, exist_ok=True, mode=0o700)
        os.chmod(self.data_root, 0o700)
        self.root = self.data_root / "data" / "library"
        self._ensure_dir(self.root)
        self.knowledge = self.root / "KNOWLEDGE"
        self.private = self.root / "PRIVATE"
        self.metadata = self.knowledge / "Metadata"
        self._ensure_dir(self.knowledge)
        self._ensure_dir(self.private)
        self._ensure_dir(self.metadata)
        for relative in CATEGORIES.values():
            self._ensure_dir(self.root / relative)
        for relative in PRIVATE_DIRS + EXPORT_DIRS:
            self._ensure_dir(self.root / relative)

    @staticmethod
    def _ensure_dir(path: Path) -> None:
        if path.exists():
            if path.is_symlink() or not path.is_dir():
                raise ValueError("Répertoire ORION non sûr.")
        else:
            path.mkdir(parents=True, mode=0o700)
        os.chmod(path, 0o700)

    def _category_dir(self, category: str) -> Path:
        key = str(category).strip().casefold()
        if key not in CATEGORIES:
            raise ValueError("Catégorie de bibliothèque inconnue.")
        target = self.root / CATEGORIES[key]
        self._ensure_dir(target)
        if not target.resolve().is_relative_to(self.knowledge.resolve()):
            raise ValueError("La catégorie sort de la bibliothèque KNOWLEDGE.")
        return target

    @staticmethod
    def _read_regular_file(source: Path, limit: int) -> bytes:
        flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_CLOEXEC", 0)
        fd = os.open(source, flags)
        try:
            info = os.fstat(fd)
            if not stat.S_ISREG(info.st_mode) or info.st_size > limit:
                raise ValueError("Fichier non régulier ou taille dépassée.")
            chunks, total = [], 0
            while True:
                part = os.read(fd, min(1024 * 1024, limit + 1 - total))
                if not part:
                    break
                chunks.append(part)
                total += len(part)
                if total > limit:
                    raise ValueError("Fichier trop volumineux.")
            if total != info.st_size:
                raise ValueError("Le fichier a changé pendant sa lecture.")
            return b"".join(chunks)
        finally:
            os.close(fd)

    @staticmethod
    def _atomic_write(destination: Path, payload: bytes, mode: int = 0o600) -> None:
        if destination.exists() and (destination.is_symlink() or not destination.is_file()):
            raise ValueError("Destination de bibliothèque non sûre.")
        fd, temporary = tempfile.mkstemp(prefix=".orion-library-", dir=destination.parent)
        try:
            os.fchmod(fd, mode)
            with os.fdopen(fd, "wb") as stream:
                stream.write(payload)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, destination)
            os.chmod(destination, mode)
            directory_fd = os.open(destination.parent, os.O_RDONLY)
            try:
                os.fsync(directory_fd)
            finally:
                os.close(directory_fd)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)

    def import_knowledge_file(self, source: str | os.PathLike[str], *,
                              category: str = "documents",
                              display_name: str | None = None,
                              provenance: str = "user_import") -> dict:
        path = Path(source).expanduser()
        if path.is_symlink() or not path.is_file():
            raise ValueError("Le document source doit être un fichier régulier.")
        original_name = _safe_component(display_name or path.name)
        suffix = Path(original_name).suffix.casefold()
        if suffix not in ALLOWED_KNOWLEDGE_SUFFIXES:
            raise ValueError("Format documentaire non pris en charge par la bibliothèque.")
        raw = self._read_regular_file(path, MAX_KNOWLEDGE_FILE_BYTES)
        digest = hashlib.sha256(raw).hexdigest()
        directory = self._category_dir(category)
        stored_name = f"{digest[:16]}-{original_name}"
        destination = directory / stored_name
        if destination.is_symlink() or (destination.exists() and not destination.is_file()):
            raise ValueError("Destination de bibliothèque non régulière.")
        duplicate = destination.exists()
        if duplicate:
            existing = self._read_regular_file(destination, MAX_KNOWLEDGE_FILE_BYTES)
            if hashlib.sha256(existing).hexdigest() != digest:
                raise FileExistsError("Le fichier existant ne correspond pas à son nom de contenu.")
        metadata = {
            "schema": "ORION-KNOWLEDGE-FILE-V1",
            "sha256": digest,
            "size_bytes": len(raw),
            "file_name": stored_name,
            "display_name": original_name,
            "category": category,
            "provenance": str(provenance)[:240],
            "format": suffix.lstrip("."),
        }
        sidecar = self.metadata / f"{digest}.json"
        encoded = (json.dumps(metadata, ensure_ascii=False, sort_keys=True, indent=2) + "\n").encode("utf-8")
        if sidecar.is_symlink() or (sidecar.exists() and not sidecar.is_file()):
            raise ValueError("Métadonnées de bibliothèque non régulières.")
        sidecar_exists = sidecar.exists()
        if sidecar_exists:
            existing_metadata = json.loads(self._read_regular_file(sidecar, 64 * 1024).decode("utf-8"))
            if (existing_metadata.get("schema") != "ORION-KNOWLEDGE-FILE-V1"
                    or existing_metadata.get("sha256") != digest
                    or existing_metadata.get("size_bytes") != len(raw)):
                raise ValueError("Métadonnées existantes incohérentes.")
        created_document = not duplicate
        created_sidecar = not sidecar_exists
        try:
            if created_document:
                self._atomic_write(destination, raw)
            if created_sidecar:
                self._atomic_write(sidecar, encoded)
        except Exception as failure:
            rollback_errors = []
            for created in (sidecar if created_sidecar else None,
                            destination if created_document else None):
                if created is not None and created.exists() and not created.is_symlink():
                    try:
                        created.unlink()
                    except OSError as rollback_error:
                        rollback_errors.append(type(rollback_error).__name__)
            if rollback_errors:
                raise RuntimeError(
                    "Import documentaire interrompu et rollback incomplet : "
                    + ", ".join(rollback_errors[:4])
                ) from failure
            raise
        return {**metadata, "path": str(destination), "duplicate": duplicate}

    def import_knowledge_bytes(self, file_name: str, raw: bytes, *,
                              category: str = "documents",
                              provenance: str = "user_import") -> dict:
        """Archive bytes from an explicitly selected document without a temp plaintext copy."""
        if not isinstance(raw, bytes) or not raw or len(raw) > MAX_KNOWLEDGE_FILE_BYTES:
            raise ValueError("Contenu documentaire vide ou trop volumineux.")
        original_name = _safe_component(file_name)
        suffix = Path(original_name).suffix.casefold()
        if suffix not in ALLOWED_KNOWLEDGE_SUFFIXES:
            raise ValueError("Format documentaire non pris en charge par la bibliothèque.")
        digest = hashlib.sha256(raw).hexdigest()
        destination = self._category_dir(category) / f"{digest[:16]}-{original_name}"
        if destination.is_symlink() or (destination.exists() and not destination.is_file()):
            raise ValueError("Destination de bibliothèque non régulière.")
        duplicate = destination.exists()
        if duplicate:
            existing = self._read_regular_file(destination, MAX_KNOWLEDGE_FILE_BYTES)
            if hashlib.sha256(existing).hexdigest() != digest:
                raise FileExistsError("Le fichier existant ne correspond pas à son nom de contenu.")
        metadata = {
            "schema": "ORION-KNOWLEDGE-FILE-V1", "sha256": digest,
            "size_bytes": len(raw), "file_name": destination.name,
            "display_name": original_name, "category": category,
            "provenance": str(provenance)[:240], "format": suffix.lstrip("."),
        }
        sidecar = self.metadata / f"{digest}.json"
        if sidecar.is_symlink() or (sidecar.exists() and not sidecar.is_file()):
            raise ValueError("Métadonnées de bibliothèque non régulières.")
        sidecar_exists = sidecar.exists()
        if sidecar_exists:
            existing_metadata = json.loads(self._read_regular_file(sidecar, 64 * 1024).decode("utf-8"))
            if (existing_metadata.get("schema") != "ORION-KNOWLEDGE-FILE-V1"
                    or existing_metadata.get("sha256") != digest
                    or existing_metadata.get("size_bytes") != len(raw)):
                raise ValueError("Métadonnées existantes incohérentes.")
        created_document = not duplicate
        created_sidecar = not sidecar_exists
        try:
            if created_document:
                self._atomic_write(destination, raw)
            if created_sidecar:
                encoded = (json.dumps(metadata, ensure_ascii=False, sort_keys=True, indent=2) + "\n").encode("utf-8")
                self._atomic_write(sidecar, encoded)
        except Exception as failure:
            rollback_errors = []
            for created in (sidecar if created_sidecar else None,
                            destination if created_document else None):
                if created is not None and created.exists() and not created.is_symlink():
                    try:
                        created.unlink()
                    except OSError as rollback_error:
                        rollback_errors.append(type(rollback_error).__name__)
            if rollback_errors:
                raise RuntimeError(
                    "Import documentaire interrompu et rollback incomplet : "
                    + ", ".join(rollback_errors[:4])
                ) from failure
            raise
        return {**metadata, "path": str(destination), "duplicate": duplicate}

    def store_private_encrypted_blob(self, name: str, plaintext: bytes, *,
                                     encryptor: Callable[[bytes], bytes],
                                     category: str = "Documents") -> dict:
        """Store private material only after authenticated encryption by CORE."""
        if not callable(encryptor) or not isinstance(plaintext, bytes) or not plaintext:
            raise ValueError("Chiffrement et contenu privé valides obligatoires.")
        if len(plaintext) > MAX_KNOWLEDGE_FILE_BYTES:
            raise ValueError("Document privé trop volumineux.")
        encrypted = encryptor(plaintext)
        if not isinstance(encrypted, bytes) or not encrypted or len(encrypted) > MAX_KNOWLEDGE_FILE_BYTES + 4096:
            raise ValueError("L'adaptateur de chiffrement n'a pas produit un blob valide.")
        if category not in PRIVATE_CATEGORY_DIRS:
            raise ValueError("Catégorie privée inconnue.")
        safe_name = _safe_component(name)
        target_dir = self.private / category
        self._ensure_dir(target_dir)
        if not target_dir.resolve().is_relative_to(self.private.resolve()):
            raise ValueError("Destination privée invalide.")
        digest = hashlib.sha256(encrypted).hexdigest()
        destination = target_dir / f"{digest[:16]}-{safe_name}.orionenc"
        if not destination.exists():
            self._atomic_write(destination, encrypted)
        return {"stored": True, "encrypted": True, "sha256": digest,
                "size_bytes": len(encrypted), "path": str(destination)}

    def has_research_fingerprint(self, fingerprint: str) -> bool:
        """Bounded duplicate check for previously archived research candidates."""
        if not re.fullmatch(r"[a-f0-9]{64}", str(fingerprint)):
            return False
        directory = self._category_dir("research")
        inspected = 0
        for path in directory.rglob("*.md"):
            if inspected >= 2_000:
                break
            inspected += 1
            if path.is_symlink() or not path.is_file() or path.stat().st_size > 64 * 1024:
                continue
            try:
                raw = self._read_regular_file(path, 64 * 1024)
                if fingerprint.encode("ascii") in raw:
                    return True
            except (OSError, ValueError):
                continue
        return False

    def export_knowledge(self, destination: str | os.PathLike[str]) -> dict:
        """Export KNOWLEDGE only; PRIVATE is structurally excluded."""
        target = Path(destination).expanduser()
        if target.exists() and (target.is_symlink() or not target.is_file()):
            raise ValueError("Destination d'export non sûre.")
        target.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        files = []
        manifest = {"schema": "ORION-KNOWLEDGE-EXPORT-V1", "files": files}
        temporary = target.with_name(target.name + ".tmp")
        if temporary.exists():
            temporary.unlink()
        try:
            with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                for path in sorted(self.knowledge.rglob("*")):
                    if path.is_symlink():
                        raise ValueError("Lien symbolique interdit dans l'export.")
                    if not path.is_file():
                        continue
                    resolved = path.resolve(strict=True)
                    if not resolved.is_relative_to(self.knowledge.resolve()):
                        raise ValueError("Fichier hors de KNOWLEDGE.")
                    relative = path.relative_to(self.knowledge).as_posix()
                    raw = self._read_regular_file(path, MAX_KNOWLEDGE_FILE_BYTES)
                    digest = hashlib.sha256(raw).hexdigest()
                    archive.writestr("KNOWLEDGE/" + relative, raw)
                    files.append({"path": relative, "sha256": digest, "size_bytes": len(raw)})
                archive.writestr(
                    "MANIFEST.json",
                    json.dumps(manifest, ensure_ascii=False, sort_keys=True, indent=2),
                )
            os.chmod(temporary, 0o600)
            os.replace(temporary, target)
        finally:
            if temporary.exists():
                temporary.unlink()
        return {"path": str(target), "file_count": len(files),
                "includes_private": False, "manifest": manifest}

    def import_knowledge_export(self, bundle_path: str | os.PathLike[str]) -> dict:
        """Verify the complete archive into private staging before publishing any file."""
        bundle = Path(bundle_path).expanduser()
        if bundle.is_symlink() or not bundle.is_file():
            raise ValueError("Archive KNOWLEDGE non régulier.")
        if bundle.stat().st_size > 512 * 1024 * 1024:
            raise ValueError("Archive KNOWLEDGE compressée supérieure à 512 Mio.")
        imported, skipped, total_bytes = [], [], 0
        published: list[tuple[Path, str]] = []
        manifest_limit = 16 * 1024 * 1024
        with tempfile.TemporaryDirectory(prefix=".orion-import-", dir=self.root) as staging_name:
            staging = Path(staging_name)
            with zipfile.ZipFile(bundle, "r") as archive:
                infos = archive.infolist()
                if not 1 <= len(infos) <= 20_001:
                    raise ValueError("Nombre d'entrées d'archive hors limites.")
                by_name = {info.filename: info for info in infos}
                if len(by_name) != len(infos) or "MANIFEST.json" not in by_name:
                    raise ValueError("Archive KNOWLEDGE dupliquée ou manifeste absent.")
                manifest_info = by_name["MANIFEST.json"]
                if (manifest_info.is_dir() or stat.S_ISLNK(manifest_info.external_attr >> 16)
                        or manifest_info.file_size > manifest_limit):
                    raise ValueError("Manifeste KNOWLEDGE trop volumineux ou invalide.")
                manifest_raw = archive.read(manifest_info)
                manifest = json.loads(manifest_raw.decode("utf-8"))
                if not isinstance(manifest, dict) or manifest.get("schema") != "ORION-KNOWLEDGE-EXPORT-V1":
                    raise ValueError("Format de manifeste KNOWLEDGE inconnu.")
                entries = manifest.get("files")
                if not isinstance(entries, list) or len(entries) > 20_000:
                    raise ValueError("Inventaire de fichiers KNOWLEDGE invalide.")

                expected_names = {"MANIFEST.json"}
                seen_paths = set()
                staged_entries = []
                for index, item in enumerate(entries):
                    if not isinstance(item, dict):
                        raise ValueError("Entrée de manifeste invalide.")
                    relative_text = item.get("path")
                    digest = item.get("sha256")
                    size = item.get("size_bytes")
                    if (not isinstance(relative_text, str) or not relative_text or len(relative_text) > 512
                            or "\\" in relative_text or "\x00" in relative_text
                            or not re.fullmatch(r"[a-f0-9]{64}", str(digest))
                            or type(size) is not int or not 0 <= size <= MAX_KNOWLEDGE_FILE_BYTES):
                        raise ValueError("Métadonnées de fichier KNOWLEDGE invalides.")
                    relative = PurePosixPath(relative_text)
                    if (not relative.parts or relative.is_absolute()
                            or relative.as_posix() != relative_text
                            or any(part in {"", ".", ".."} for part in relative.parts)):
                        raise ValueError("Chemin interdit dans l'archive KNOWLEDGE.")
                    if relative_text in seen_paths:
                        raise ValueError("Chemin répété dans le manifeste KNOWLEDGE.")
                    seen_paths.add(relative_text)
                    allowed_roots = {Path(value).parts[1] for value in CATEGORIES.values()} | {"Metadata"}
                    if relative.parts[0] not in allowed_roots:
                        raise ValueError("Le fichier sort des catégories KNOWLEDGE autorisées.")

                    archive_name = "KNOWLEDGE/" + relative.as_posix()
                    expected_names.add(archive_name)
                    info = by_name.get(archive_name)
                    if info is None or info.is_dir() or stat.S_ISLNK(info.external_attr >> 16):
                        raise ValueError("Fichier absent, répertoire ou lien symbolique dans l'archive.")
                    if info.file_size != size or size > MAX_KNOWLEDGE_FILE_BYTES:
                        raise ValueError("Taille de fichier incohérente ou hors limites.")
                    total_bytes += size
                    if total_bytes > 1024 * 1024 * 1024:
                        raise ValueError("Archive KNOWLEDGE supérieure à 1 Gio.")

                    destination = self.knowledge.joinpath(*relative.parts)
                    parent = destination.parent
                    resolved_parent = parent.resolve(strict=False)
                    if not resolved_parent.is_relative_to(self.knowledge.resolve()):
                        raise ValueError("Destination KNOWLEDGE hors de la bibliothèque.")
                    ancestor = parent
                    while ancestor != self.knowledge and ancestor != ancestor.parent:
                        if ancestor.is_symlink():
                            raise ValueError("Lien symbolique interdit dans le chemin KNOWLEDGE.")
                        ancestor = ancestor.parent
                    if destination.is_symlink():
                        raise ValueError("Conflit avec une destination symbolique.")
                    if destination.exists():
                        if not destination.is_file():
                            raise ValueError("Conflit avec une destination non régulière.")
                        existing = self._read_regular_file(destination, MAX_KNOWLEDGE_FILE_BYTES)
                        if hashlib.sha256(existing).hexdigest() != digest:
                            raise FileExistsError("Un fichier différent existe déjà à cette destination.")
                        skipped.append(relative_text)

                    staged = staging / f"{index:05d}.stage"
                    hasher = hashlib.sha256()
                    written = 0
                    with archive.open(info, "r") as source, staged.open("xb") as target:
                        while True:
                            block = source.read(1024 * 1024)
                            if not block:
                                break
                            written += len(block)
                            if written > size or written > MAX_KNOWLEDGE_FILE_BYTES:
                                raise ValueError("Fichier KNOWLEDGE décompressé au-delà de sa taille déclarée.")
                            hasher.update(block)
                            target.write(block)
                        target.flush()
                        os.fsync(target.fileno())
                    if written != size or hasher.hexdigest() != digest:
                        raise ValueError("Empreinte ou taille du fichier KNOWLEDGE invalide.")
                    staged_entries.append((staged, destination, relative_text, digest))

                if set(by_name) != expected_names:
                    raise ValueError("L'archive contient des entrées non déclarées dans son manifeste.")

            # Publication starts only after every entry and every existing conflict
            # has been validated. Any ordinary exception rolls back files already moved.
            try:
                for staged, destination, relative_text, digest in staged_entries:
                    if relative_text in skipped:
                        continue
                    parent = destination.parent
                    missing = []
                    ancestor = parent
                    while ancestor != self.knowledge and not ancestor.exists():
                        missing.append(ancestor)
                        ancestor = ancestor.parent
                    if ancestor.is_symlink() or not ancestor.resolve(strict=True).is_relative_to(self.knowledge.resolve()):
                        raise ValueError("Répertoire parent KNOWLEDGE non sûr.")
                    for directory in reversed(missing):
                        self._ensure_dir(directory)
                    if destination.exists() or destination.is_symlink():
                        raise FileExistsError("La destination a changé pendant l'import KNOWLEDGE.")
                    os.replace(staged, destination)
                    # Track the move immediately so a chmod/fsync failure also
                    # rolls this newly published file back.
                    published.append((destination, digest))
                    os.chmod(destination, 0o600)
                    directory_fd = os.open(parent, os.O_RDONLY)
                    try:
                        os.fsync(directory_fd)
                    finally:
                        os.close(directory_fd)
                    imported.append(str(destination))
            except Exception:
                rollback_errors = []
                for destination, digest in reversed(published):
                    try:
                        if destination.is_symlink() or not destination.is_file():
                            raise ValueError("Fichier publié devenu non régulier pendant le rollback.")
                        current = self._read_regular_file(destination, MAX_KNOWLEDGE_FILE_BYTES)
                        if hashlib.sha256(current).hexdigest() == digest:
                            destination.unlink()
                    except Exception as rollback_error:
                        rollback_errors.append(type(rollback_error).__name__)
                if rollback_errors:
                    raise RuntimeError(
                        "Import KNOWLEDGE interrompu et rollback incomplet : "
                        + ", ".join(rollback_errors[:8])
                    )
                raise

        return {"imported": len(imported), "skipped": len(skipped),
                "total_bytes": total_bytes, "paths": imported}

    def export_private_encrypted(self, destination: str | os.PathLike[str]) -> dict:
        """Export ciphertext blobs only; no plaintext private content is ever packaged."""
        target = Path(destination).expanduser()
        if target.exists() and (target.is_symlink() or not target.is_file()):
            raise ValueError("Destination d'export privé non sûre.")
        target.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        files = []
        manifest = {"schema": "ORION-PRIVATE-ENCRYPTED-EXPORT-V1", "encrypted_only": True, "files": files}
        temporary = target.with_name(target.name + ".tmp")
        if temporary.exists():
            temporary.unlink()
        try:
            with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_STORED) as archive:
                for path in sorted(self.private.rglob("*.orionenc")):
                    if path.is_symlink() or not path.is_file():
                        raise ValueError("Fichier privé non régulier refusé.")
                    if not path.resolve(strict=True).is_relative_to(self.private.resolve()):
                        raise ValueError("Fichier privé hors de son coffre.")
                    relative = path.relative_to(self.private).as_posix()
                    raw = self._read_regular_file(path, MAX_KNOWLEDGE_FILE_BYTES + 4096)
                    digest = hashlib.sha256(raw).hexdigest()
                    archive.writestr("PRIVATE_ENCRYPTED/" + relative, raw)
                    files.append({"path": relative, "sha256": digest, "size_bytes": len(raw)})
                archive.writestr("MANIFEST.json", json.dumps(manifest, sort_keys=True, indent=2))
            os.chmod(temporary, 0o600)
            os.replace(temporary, target)
        finally:
            if temporary.exists():
                temporary.unlink()
        return {"path": str(target), "file_count": len(files),
                "encrypted_only": True, "manifest": manifest}

    def status(self) -> dict:
        count = sum(1 for path in self.knowledge.rglob("*") if path.is_file() and not path.is_symlink())
        return {
            "available": True, "root": str(self.root), "knowledge_files": count,
            "knowledge_categories": sorted(CATEGORIES),
            "private_separated": self.private.is_dir(),
            "private_plaintext_import": False, "export_format": "zip+manifest",
        }
