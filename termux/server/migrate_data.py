#!/usr/bin/env python3
"""Migration non destructive des anciennes données du dépôt vers HOME privé."""
from __future__ import annotations

import os
import shutil
import sqlite3
from datetime import datetime
from pathlib import Path

from modules.paths import DATA_ROOT

SERVER_ROOT = Path(__file__).resolve().parent
LEGACY_ROOT = SERVER_ROOT / "data"
STAMP = datetime.now().strftime("%Y%m%d-%H%M%S")


def database_is_empty(path: Path) -> bool:
    try:
        with sqlite3.connect(str(path), timeout=5) as db:
            tables = db.execute(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
            ).fetchall()
            for (table_name,) in tables:
                count = db.execute(f'SELECT COUNT(*) FROM "{table_name}"').fetchone()[0]
                if count:
                    return False
            return True
    except sqlite3.Error:
        return False


def private_copy(source: Path, destination: Path) -> Path:
    destination.parent.mkdir(parents=True, exist_ok=True)
    if destination.exists():
        if source.suffix.lower() in {".db", ".sqlite", ".sqlite3"} and database_is_empty(destination):
            empty_backup = destination.with_name(destination.name + ".empty-before-migration")
            suffix = 1
            while empty_backup.exists():
                empty_backup = destination.with_name(destination.name + f".empty-before-migration-{suffix}")
                suffix += 1
            os.replace(destination, empty_backup)
            for suffix in ("-wal", "-shm"):
                sidecar = Path(str(destination) + suffix)
                if sidecar.exists():
                    os.replace(sidecar, Path(str(empty_backup) + suffix))
        else:
            destination = destination.with_name(destination.name + ".legacy-" + STAMP)
            suffix = 1
            while destination.exists():
                destination = destination.with_name(destination.name + f"-{suffix}")
                suffix += 1

    if source.suffix.lower() in {".db", ".sqlite", ".sqlite3"}:
        src_db = sqlite3.connect(str(source), timeout=20)
        try:
            dst_db = sqlite3.connect(str(destination), timeout=20)
            try:
                src_db.backup(dst_db)
                dst_db.commit()
            finally:
                dst_db.close()
        finally:
            src_db.close()
    else:
        temporary = destination.with_name(destination.name + ".migration-tmp")
        shutil.copy2(source, temporary)
        os.replace(temporary, destination)

    try:
        os.chmod(destination, 0o600)
    except OSError:
        pass
    return destination


def rewrite_document_paths(database: Path, copied_paths: dict[str, Path]) -> None:
    if not database.exists():
        return
    with sqlite3.connect(str(database), timeout=15) as db:
        try:
            rows = db.execute("SELECT id, chemin FROM documents").fetchall()
        except sqlite3.Error:
            return
        for document_id, old_path in rows:
            replacement = copied_paths.get(str(Path(old_path).resolve()))
            if replacement is None:
                old_originals = LEGACY_ROOT / "documents" / "originaux"
                try:
                    relative = Path(old_path).resolve().relative_to(old_originals.resolve())
                    candidate = DATA_ROOT / "documents" / "originaux" / relative
                    if candidate.exists():
                        replacement = candidate
                except (ValueError, OSError):
                    replacement = None
            if replacement is not None:
                db.execute(
                    "UPDATE documents SET chemin=? WHERE id=?",
                    (str(replacement), document_id),
                )
        db.commit()


def main() -> int:
    if not LEGACY_ROOT.exists():
        print("Aucune ancienne donnée termux/server/data à migrer.")
        print(f"Dossier privé utilisé : {DATA_ROOT}")
        return 0

    copied_paths: dict[str, Path] = {}
    database_targets: list[Path] = []
    copied = 0
    conflicts = 0

    # Si une base active contient déjà des enregistrements, ne jamais mélanger
    # deux ensembles chiffrés potentiellement associés à des clés différentes.
    active_records = False
    if DATA_ROOT.exists():
        legacy_archive = DATA_ROOT / "legacy_import"
        for current_db in DATA_ROOT.rglob("*"):
            if legacy_archive in current_db.parents:
                continue
            if current_db.is_file() and current_db.suffix.lower() in {".db", ".sqlite", ".sqlite3"}:
                if not database_is_empty(current_db):
                    active_records = True
                    break

    preserve_legacy_all = active_records
    if not preserve_legacy_all:
        for key_name in ("data_encryption.key", "token_secret.key"):
            old_key = LEGACY_ROOT / "security" / key_name
            current_key = DATA_ROOT / "security" / key_name
            if old_key.is_file() and current_key.is_file():
                try:
                    different = old_key.read_bytes() != current_key.read_bytes()
                except OSError:
                    different = True
                if different:
                    backup = current_key.with_name(current_key.name + ".empty-before-migration")
                    suffix = 1
                    while backup.exists():
                        backup = current_key.with_name(current_key.name + f".empty-before-migration-{suffix}")
                        suffix += 1
                    current_key.parent.mkdir(parents=True, exist_ok=True)
                    os.replace(current_key, backup)

    legacy_import_root = DATA_ROOT / "legacy_import" / STAMP
    for source in sorted(LEGACY_ROOT.rglob("*")):
        if source.is_symlink() or not source.is_file() or source.name.endswith(("-wal", "-shm", ".tmp")):
            continue
        relative = source.relative_to(LEGACY_ROOT)
        destination = (
            legacy_import_root / relative
            if preserve_legacy_all else DATA_ROOT / relative
        )
        conflict = destination.exists()
        empty_database = (
            conflict
            and source.suffix.lower() in {".db", ".sqlite", ".sqlite3"}
            and database_is_empty(destination)
        )
        actual = private_copy(source, destination)
        copied_paths[str(source.resolve())] = actual
        if relative.as_posix() == "documents/index/orion_documents.db":
            database_targets.append(actual)
        if conflict and not empty_database:
            conflicts += 1
        else:
            copied += 1

    for database in database_targets:
        rewrite_document_paths(database, copied_paths)

    for folder in (DATA_ROOT, *[p for p in DATA_ROOT.rglob("*") if p.is_dir()]):
        try:
            os.chmod(folder, 0o700)
        except OSError:
            pass

    print("Migration terminée sans suppression des anciennes données.")
    if preserve_legacy_all:
        print("Des données privées actives existent déjà : l'ancien ensemble complet a été isolé dans legacy_import pour éviter de mélanger des clés ou des bases.")
    print(f"Fichiers copiés : {copied}")
    print(f"Conflits conservés sous un nom .legacy-* : {conflicts}")
    print(f"Nouveau dossier privé : {DATA_ROOT}")
    print(f"Anciennes données conservées : {LEGACY_ROOT}")
    if preserve_legacy_all:
        print(f"Ancien ensemble isolé : {legacy_import_root}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
