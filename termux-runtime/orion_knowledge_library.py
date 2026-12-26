"""Portable local knowledge library and isolated private vault for ORION.

Knowledge files are stored as ordinary files with provenance manifests so they
can be exported independently of Qwen. Private documents are accepted only
through an injected authenticated-encryption adapter; plaintext is never
written by this module.
"""
from __future__ import annotations

import hashlib
import io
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
        duplicate = destination.exists()
        if not duplicate:
            self._atomic_write(destination, raw)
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
        if not sidecar.exists():
            self._atomic_write(sidecar, encoded)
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
        duplicate = destination.exists()
        if not duplicate:
            self._atomic_write(destination, raw)
        metadata = {
            "schema": "ORION-KNOWLEDGE-FILE-V1", "sha256": digest,
            "size_bytes": len(raw), "file_name": destination.name,
            "display_name": original_name, "category": category,
            "provenance": str(provenance)[:240], "format": suffix.lstrip("."),
        }
        sidecar = self.metadata / f"{digest}.json"
        if not sidecar.exists():
            encoded = (json.dumps(metadata, ensure_ascii=False, sort_keys=True, indent=2) + "\n").encode("utf-8")
            self._atomic_write(sidecar, encoded)
        return {**metadata, "path": str(destination), "duplicate": duplicate}

    def list_human_review_logs(self, limit: int = 100) -> dict:
        """List only consent-archived premise review annotations in KNOWLEDGE/Research."""
        if type(limit) is not int or not 1 <= limit <= 200:
            raise ValueError("Limite du journal hors bornes.")
        directory = self._category_dir("research")
        entries = []
        inspected = 0
        for path in sorted(directory.glob("*-premise-review-*.json"), key=lambda item: item.name, reverse=True):
            if inspected >= 2_000 or len(entries) >= limit:
                break
            inspected += 1
            if path.is_symlink() or not path.is_file():
                continue
            try:
                raw = self._read_regular_file(path, 64 * 1024)
                record = json.loads(raw.decode("utf-8"))
                if not isinstance(record, dict) or record.get("human_annotation_only") is not True:
                    continue
                digest = hashlib.sha256(raw).hexdigest()
                sidecar_path = self.metadata / f"{digest}.json"
                metadata_ok = False
                if sidecar_path.is_file() and not sidecar_path.is_symlink():
                    metadata = json.loads(self._read_regular_file(sidecar_path, 16 * 1024).decode("utf-8"))
                    metadata_ok = (
                        isinstance(metadata, dict)
                        and metadata.get("sha256") == digest
                        and metadata.get("file_name") == path.name
                        and metadata.get("category") == "research"
                    )
                entries.append({
                    "file_name": path.name,
                    "sha256": digest,
                    "integrity": "verified" if metadata_ok else "metadata_mismatch",
                    "at": str((record.get("decision") or {}).get("at", ""))[:40],
                    "claim_id": str((record.get("candidate") or {}).get("claim_id", ""))[:32],
                    "premise": str((record.get("candidate") or {}).get("premise", ""))[:240],
                    "decision": str((record.get("decision") or {}).get("to", ""))[:40],
                })
            except (OSError, ValueError, UnicodeDecodeError, json.JSONDecodeError):
                entries.append({
                    "file_name": path.name, "sha256": None,
                    "integrity": "unreadable", "at": "", "claim_id": "",
                    "premise": "Contenu illisible", "decision": "",
                })
        entries.sort(key=lambda item: item.get("at", ""), reverse=True)
        return {
            "category": "KNOWLEDGE/Research",
            "entries": entries,
            "limit": limit,
            "truncated": inspected >= 2_000,
            "private_excluded": True,
        }

    def read_human_review_log(self, file_name: str) -> dict:
        """Read one allowlisted review-log basename and verify its content digest."""
        name = str(file_name or "")
        if not re.fullmatch(r"[a-f0-9]{16}-premise-review-[A-Za-z0-9_-]{1,32}-[01]-[A-Za-z0-9T]+\.json", name):
            raise ValueError("Nom de journal de revue invalide.")
        path = self._category_dir("research") / name
        if path.is_symlink() or not path.is_file():
            raise FileNotFoundError("Journal de revue introuvable.")
        raw = self._read_regular_file(path, 64 * 1024)
        record = json.loads(raw.decode("utf-8"))
        if not isinstance(record, dict) or record.get("human_annotation_only") is not True:
            raise ValueError("Le fichier sélectionné n'est pas une annotation de revue admissible.")
        digest = hashlib.sha256(raw).hexdigest()
        sidecar_path = self.metadata / f"{digest}.json"
        metadata_ok = False
        if sidecar_path.is_file() and not sidecar_path.is_symlink():
            metadata = json.loads(self._read_regular_file(sidecar_path, 16 * 1024).decode("utf-8"))
            metadata_ok = (
                isinstance(metadata, dict)
                and metadata.get("sha256") == digest
                and metadata.get("file_name") == name
                and metadata.get("category") == "research"
            )
        return {
            "file_name": name,
            "sha256": digest,
            "integrity": "verified" if metadata_ok else "metadata_mismatch",
            "record": record,
            "private_excluded": True,
            "human_annotation_only": True,
            "core_validation_changed": False,
            "evidence_status_unchanged": True,
        }

    def export_human_review_logs(self, file_names: list[str]) -> dict:
        """Export selected human annotations with a portable, unsigned manifest."""
        if not isinstance(file_names, list) or not 1 <= len(file_names) <= 100:
            raise ValueError("Sélection d'export hors limites.")
        pattern = r"[a-f0-9]{16}-premise-review-[A-Za-z0-9_-]{1,32}-[01]-[A-Za-z0-9T]+\\.json"
        if any(not isinstance(name, str) or not re.fullmatch(pattern, name) for name in file_names):
            raise ValueError("La sélection contient un nom de fichier invalide.")
        if len(set(file_names)) != len(file_names):
            raise ValueError("La sélection contient des doublons.")
        directory = self._category_dir("research")
        payloads, manifest_files, total = {}, [], 0
        for name in sorted(file_names):
            path = directory / name
            if path.is_symlink() or not path.is_file():
                raise FileNotFoundError("Une décision sélectionnée est introuvable.")
            raw = self._read_regular_file(path, 64 * 1024)
            record = json.loads(raw.decode("utf-8"))
            if not isinstance(record, dict) or record.get("human_annotation_only") is not True:
                raise ValueError("Un fichier sélectionné n'est pas une annotation humaine.")
            total += len(raw)
            if total > 8 * 1024 * 1024:
                raise ValueError("Export supérieur à 8 Mio.")
            payloads[name] = raw
            manifest_files.append({
                "path": "review-logs/" + name,
                "sha256": hashlib.sha256(raw).hexdigest(),
                "size_bytes": len(raw),
                "human_annotation_only": True,
            })
        from datetime import datetime, timezone
        manifest = {
            "schema": "ORION-HUMAN-REVIEW-EXPORT-V1",
            "created_at": datetime.now(timezone.utc).isoformat(),
            "file_count": len(manifest_files),
            "files": manifest_files,
            "private_included": False,
            "scientific_validation_changed": False,
            "signature": None,
        }
        manifest_raw = (json.dumps(manifest, ensure_ascii=False, sort_keys=True, indent=2) + "\\n").encode("utf-8")
        manifest_digest = hashlib.sha256(manifest_raw).hexdigest()
        output = io.BytesIO()
        with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            for name, raw in payloads.items():
                archive.writestr("review-logs/" + name, raw)
            archive.writestr("MANIFEST.json", manifest_raw)
            archive.writestr("MANIFEST.sha256", manifest_digest + "  MANIFEST.json\\n")
        return {
            "archive": output.getvalue(),
            "file_count": len(manifest_files),
            "manifest_sha256": manifest_digest,
            "includes_private": False,
            "signed": False,
        }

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
        """Verify and import a portable KNOWLEDGE ZIP without path traversal or overwrite conflicts."""
        bundle = Path(bundle_path).expanduser()
        if bundle.is_symlink() or not bundle.is_file():
            raise ValueError("Archive KNOWLEDGE non régulier.")
        imported, skipped, total_bytes = [], [], 0
        with zipfile.ZipFile(bundle, "r") as archive:
            infos = archive.infolist()
            if not 1 <= len(infos) <= 20_001:
                raise ValueError("Nombre d'entrées d'archive hors limites.")
            by_name = {info.filename: info for info in infos}
            if len(by_name) != len(infos) or "MANIFEST.json" not in by_name:
                raise ValueError("Archive KNOWLEDGE dupliquée ou manifeste absent.")
            manifest_raw = archive.read(by_name["MANIFEST.json"])
            manifest = json.loads(manifest_raw.decode("utf-8"))
            if not isinstance(manifest, dict) or manifest.get("schema") != "ORION-KNOWLEDGE-EXPORT-V1":
                raise ValueError("Format de manifeste KNOWLEDGE inconnu.")
            entries = manifest.get("files")
            if not isinstance(entries, list) or len(entries) > 20_000:
                raise ValueError("Inventaire de fichiers KNOWLEDGE invalide.")
            expected_names = {"MANIFEST.json"}
            for item in entries:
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
                if relative.is_absolute() or any(part in {"", ".", ".."} for part in relative.parts):
                    raise ValueError("Chemin interdit dans l'archive KNOWLEDGE.")
                if relative.parts[0] not in {Path(value).parts[1] for value in CATEGORIES.values()} | {"Metadata"}:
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
                raw = archive.read(info)
                if len(raw) != size or not hashlib.sha256(raw).hexdigest() == digest:
                    raise ValueError("Empreinte ou taille du fichier KNOWLEDGE invalide.")
                destination = self.knowledge.joinpath(*relative.parts)
                parent = destination.parent
                self._ensure_dir(parent)
                if not parent.resolve().is_relative_to(self.knowledge.resolve()):
                    raise ValueError("Destination KNOWLEDGE hors de la bibliothèque.")
                if destination.exists():
                    if destination.is_symlink() or not destination.is_file():
                        raise ValueError("Conflit avec une destination non régulière.")
                    existing = self._read_regular_file(destination, MAX_KNOWLEDGE_FILE_BYTES)
                    if hashlib.sha256(existing).hexdigest() != digest:
                        raise FileExistsError("Un fichier différent existe déjà à cette destination.")
                    skipped.append(relative_text)
                else:
                    self._atomic_write(destination, raw)
                    imported.append(str(destination))
            if set(by_name) != expected_names:
                raise ValueError("L'archive contient des entrées non déclarées dans son manifeste.")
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
