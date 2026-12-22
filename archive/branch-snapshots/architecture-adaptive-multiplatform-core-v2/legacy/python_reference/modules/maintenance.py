"""Sauvegardes locales vérifiables d'ORION.

Ne chiffre pas les archives : elles peuvent contenir des données personnelles.
Conserver les archives dans un emplacement privé et ne pas les publier.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sqlite3
import tempfile
import zipfile
from datetime import datetime, timezone
from pathlib import Path

BASE = Path(__file__).resolve().parents[1]
JSON_DATA = {Path("data/projets_en_attente.json")}


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _database_files(base: Path) -> list[Path]:
    found = []
    for path in base.rglob("*"):
        if not path.is_file() or path.is_symlink():
            continue
        rel = path.relative_to(base)
        if any(part in {"backups", "__pycache__", ".git", ".venv", "venv"} for part in rel.parts):
            continue
        if path.suffix.lower() in {".db", ".sqlite", ".sqlite3"}:
            found.append(path)
    return sorted(found)


def _snapshot_database(source: Path, destination: Path) -> None:
    src = sqlite3.connect(f"file:{source}?mode=ro", uri=True, timeout=10)
    dst = sqlite3.connect(destination)
    try:
        check = src.execute("PRAGMA quick_check").fetchone()
        if not check or check[0] != "ok":
            raise RuntimeError(f"Base SQLite invalide : {source.name}")
        src.backup(dst)
        result = dst.execute("PRAGMA integrity_check").fetchone()
        if not result or result[0] != "ok":
            raise RuntimeError(f"Copie SQLite invalide : {source.name}")
    finally:
        dst.close()
        src.close()


def create_backup(base_dir: str | Path = BASE, backup_dir: str | Path | None = None) -> dict:
    base = Path(base_dir).resolve()
    if not base.is_dir():
        raise ValueError("Dossier ORION introuvable.")
    destination = Path(backup_dir).resolve() if backup_dir else base / "backups" / "automatic"
    destination.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix="orion_backup_") as temp_name:
        temp = Path(temp_name)
        entries: list[tuple[Path, str]] = []
        for source in _database_files(base):
            rel = source.relative_to(base)
            snapshot = temp / rel
            snapshot.parent.mkdir(parents=True, exist_ok=True)
            _snapshot_database(source, snapshot)
            entries.append((snapshot, rel.as_posix()))

        for rel in JSON_DATA:
            source = base / rel
            if source.is_file() and not source.is_symlink():
                target = temp / rel
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(source.read_bytes())
                entries.append((target, rel.as_posix()))

        if not entries:
            raise RuntimeError("Aucune donnée prise en charge à sauvegarder.")

        manifest = {
            "format": 1,
            "application": "ORION",
            "created_at": datetime.now(timezone.utc).isoformat(),
            "files": [
                {"path": name, "size": path.stat().st_size, "sha256": _sha256(path)}
                for path, name in sorted(entries, key=lambda item: item[1])
            ],
        }
        manifest_path = temp / "manifest.json"
        manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")

        stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        archive = destination / f"orion_backup_{stamp}.zip"
        counter = 1
        while archive.exists():
            archive = destination / f"orion_backup_{stamp}_{counter}.zip"
            counter += 1
        temporary_archive = archive.with_suffix(".zip.tmp")
        try:
            with zipfile.ZipFile(temporary_archive, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                for path, name in entries:
                    zf.write(path, name)
                zf.write(manifest_path, "manifest.json")
            with zipfile.ZipFile(temporary_archive, "r") as zf:
                bad = zf.testzip()
                if bad:
                    raise RuntimeError(f"Archive ZIP endommagée : {bad}")
            os.replace(temporary_archive, archive)
        finally:
            if temporary_archive.exists():
                temporary_archive.unlink()

    return {"archive": str(archive), "files": len(manifest["files"]), "bytes": archive.stat().st_size}


def verify_backup(archive_path: str | Path) -> dict:
    archive = Path(archive_path)
    with zipfile.ZipFile(archive, "r") as zf:
        if zf.testzip():
            raise RuntimeError("Archive ZIP endommagée.")
        manifest = json.loads(zf.read("manifest.json").decode("utf-8"))
        for item in manifest.get("files", []):
            name = item["path"]
            if name.startswith("/") or ".." in Path(name).parts or name not in zf.namelist():
                raise RuntimeError("Chemin de sauvegarde invalide.")
            data = zf.read(name)
            if len(data) != item["size"] or hashlib.sha256(data).hexdigest() != item["sha256"]:
                raise RuntimeError(f"Intégrité incorrecte : {name}")
    return {"valid": True, "files": len(manifest.get("files", [])), "created_at": manifest.get("created_at")}


def main() -> int:
    parser = argparse.ArgumentParser(description="Sauvegarde et vérification des données ORION")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("backup", help="Créer une sauvegarde vérifiée")
    check = sub.add_parser("verify", help="Vérifier une archive existante")
    check.add_argument("archive")
    args = parser.parse_args()
    result = create_backup() if args.command == "backup" else verify_backup(args.archive)
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
