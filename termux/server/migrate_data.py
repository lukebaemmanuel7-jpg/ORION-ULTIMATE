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


def private_copy(source: Path, destination: Path) -> Path:
    destination.parent.mkdir(parents=True, exist_ok=True)
    if destination.exists():
        legacy = destination.with_name(destination.name + ".legacy-" + STAMP)
        if legacy.exists():
            return legacy
        destination = legacy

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


def migrate_document_paths() -> None:
    old_db = DATA_ROOT / "documents" / "index" / "orion_documents.db"
    old_files = LEGACY_ROOT / "documents" / "originaux"
    new_files = DATA_ROOT / "documents" / "originaux"
    if not old_db.exists():
        return
    try:
        with sqlite3.connect(str(old_db), timeout=10) as db:
            db.execute(
                "UPDATE documents SET chemin = REPLACE(chemin, ?, ?) "
                "WHERE chemin LIKE ?",
                (str(old_files), str(new_files), str(old_files) + "%"),
            )
            db.commit()
    except sqlite3.Error:
        # Ancienne version du schéma : ne jamais bloquer ni effacer la base.
        pass


def main() -> int:
    if not LEGACY_ROOT.exists():
        print("Aucune ancienne donnée termux/server/data à migrer.")
        print(f"Dossier privé utilisé : {DATA_ROOT}")
        return 0

    copied = 0
    preserved = 0
    for source in sorted(LEGACY_ROOT.rglob("*")):
        if not source.is_file() or source.name.endswith(("-wal", "-shm", ".tmp")):
            continue
        relative = source.relative_to(LEGACY_ROOT)
        destination = DATA_ROOT / relative
        existed = destination.exists()
        private_copy(source, destination)
        if existed:
            preserved += 1
        else:
            copied += 1

    migrate_document_paths()
    for folder in (DATA_ROOT, *[p for p in DATA_ROOT.rglob("*") if p.is_dir()]):
        try:
            os.chmod(folder, 0o700)
        except OSError:
            pass

    print("Migration terminée sans suppression des anciennes données.")
    print(f"Fichiers copiés : {copied}")
    print(f"Conflits conservés sous un nom .legacy-* : {preserved}")
    print(f"Nouveau dossier privé : {DATA_ROOT}")
    print(f"Anciennes données conservées : {LEGACY_ROOT}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
