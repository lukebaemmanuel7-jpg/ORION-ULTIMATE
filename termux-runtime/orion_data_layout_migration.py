"""Explicit, resumable migration from the former nested Termux data/data layout.

Copies only portable memory-domain folders. It never deletes or edits the source.
Conflicts are detected during a complete preflight before any copy begins.
"""
from __future__ import annotations

import hashlib
import os
from pathlib import Path
import tempfile

CATEGORIES = ("memory", "knowledge", "conversations", "documents", "tasks", "security")
MAX_FILES = 50_000
MAX_TOTAL_BYTES = 8 * 1024 * 1024 * 1024


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _ensure_directory(path: Path) -> None:
    if path.exists():
        if path.is_symlink() or not path.is_dir():
            raise ValueError(f"Répertoire de migration non sûr: {path.name}")
    else:
        path.mkdir(mode=0o700)
    os.chmod(path, 0o700)


def migrate_legacy_nested_data(data_container: str | os.PathLike[str], *,
                               confirmed: bool = False) -> dict:
    """Plan first; copy only with confirmed=True. Source data is never removed."""
    root = Path(data_container).expanduser()
    if root.is_symlink():
        raise ValueError("La racine ORION ne peut pas être un lien symbolique.")
    root.mkdir(parents=True, exist_ok=True, mode=0o700)
    if root.is_symlink() or not root.is_dir():
        raise ValueError("La racine ORION doit être un dossier réel.")
    os.chmod(root, 0o700)

    destination = root / "data"
    _ensure_directory(destination)
    source = destination / "data"
    if source.is_symlink():
        raise ValueError("L'ancien dossier data/data/ ne peut pas être un lien symbolique.")
    if not source.exists():
        return {"status": "no_legacy_layout", "files": 0, "bytes": 0, "copied": 0, "identical": 0}
    if not source.is_dir():
        raise ValueError("L'ancien dossier data/data n'est pas un dossier sûr.")

    plan = []
    total_bytes = 0
    for category in CATEGORIES:
        source_category = source / category
        if source_category.is_symlink():
            raise ValueError("Ancienne catégorie non sûre: " + category)
        if not source_category.exists():
            continue
        if not source_category.is_dir():
            raise ValueError(f"Ancienne catégorie non sûre: {category}")
        for current, dirs, names in os.walk(source_category, followlinks=False):
            current_path = Path(current)
            for name in dirs:
                child = current_path / name
                if child.is_symlink() or not child.is_dir():
                    raise ValueError("Lien ou dossier invalide dans l'ancienne mémoire.")
            for name in names:
                item = current_path / name
                if item.is_symlink() or not item.is_file():
                    raise ValueError("Fichier non régulier dans l'ancienne mémoire.")
                relative = item.relative_to(source)
                size = item.stat().st_size
                total_bytes += size
                if len(plan) >= MAX_FILES or total_bytes > MAX_TOTAL_BYTES:
                    raise ValueError("Migration dépassant les quotas autorisés.")
                target = destination / relative
                parent_cursor = destination
                for component in relative.parts[:-1]:
                    parent_cursor = parent_cursor / component
                    if parent_cursor.is_symlink():
                        raise ValueError("Parent de destination symbolique: " + component)
                    if parent_cursor.exists() and not parent_cursor.is_dir():
                        raise ValueError("Parent de destination non régulier: " + component)
                digest = _sha256(item)
                if target.is_symlink():
                    raise ValueError("Collision avec une destination symbolique.")
                if target.exists():
                    if not target.is_file():
                        raise ValueError("Collision avec une destination non régulière.")
                    if _sha256(target) != digest:
                        raise FileExistsError(f"Collision de données: {relative.as_posix()}")
                    state = "identical"
                else:
                    state = "copy"
                plan.append((item, target, size, digest, state))

    report = {
        "status": "planned" if not confirmed else "copied",
        "files": len(plan),
        "bytes": total_bytes,
        "copied": 0,
        "identical": sum(1 for item in plan if item[4] == "identical"),
    }
    if not confirmed:
        return report

    # Complete preflight above ensures conflicts are known before writes start.
    for source_file, target, _size, digest, state in plan:
        if state == "identical":
            continue
        parent = target.parent
        # Build and validate each destination parent without following symlinks.
        missing = []
        cursor = parent
        while cursor != destination and not cursor.exists():
            missing.append(cursor)
            cursor = cursor.parent
        if cursor.is_symlink() or not cursor.is_dir():
            raise ValueError("Parent de destination non sûr.")
        for directory in reversed(missing):
            _ensure_directory(directory)
        _ensure_directory(parent)
        fd, temporary = tempfile.mkstemp(prefix=".orion-migrate-", suffix=".tmp", dir=parent)
        try:
            with os.fdopen(fd, "wb") as output, source_file.open("rb") as input_stream:
                for chunk in iter(lambda: input_stream.read(1024 * 1024), b""):
                    output.write(chunk)
                output.flush()
                os.fsync(output.fileno())
            temp_path = Path(temporary)
            if _sha256(temp_path) != digest:
                raise IOError("Empreinte incorrecte pendant la copie.")
            target_fd = None
            try:
                # Android/Termux may not expose os.link(). O_EXCL provides a
                # portable no-overwrite creation primitive on the destination.
                flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
                if hasattr(os, "O_NOFOLLOW"):
                    flags |= os.O_NOFOLLOW
                try:
                    target_fd = os.open(target, flags, 0o600)
                except FileExistsError:
                    if target.is_symlink() or not target.is_file() or _sha256(target) != digest:
                        raise FileExistsError(f"Collision apparue pendant la copie: {target.name}")
                    report["identical"] += 1
                else:
                    with temp_path.open("rb") as source_stream, os.fdopen(target_fd, "wb") as output_stream:
                        target_fd = None
                        for chunk in iter(lambda: source_stream.read(1024 * 1024), b""):
                            output_stream.write(chunk)
                        output_stream.flush()
                        os.fsync(output_stream.fileno())
                    if _sha256(target) != digest:
                        target.unlink(missing_ok=True)
                        raise IOError("Empreinte incorrecte après copie.")
                    report["copied"] += 1
                temp_path.unlink(missing_ok=True)
                directory_fd = os.open(parent, os.O_RDONLY)
                try:
                    os.fsync(directory_fd)
                finally:
                    os.close(directory_fd)
            finally:
                if target_fd is not None:
                    os.close(target_fd)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)
    return report
