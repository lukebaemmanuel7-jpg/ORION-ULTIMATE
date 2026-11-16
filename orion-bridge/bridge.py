#!/usr/bin/env python3
"""ORION BRIDGE v0.1 — diagnostic local, lecture seule par défaut.

Aucune commande shell n'est exécutée. Aucun serveur réseau n'est ouvert.
Les fichiers sensibles, bases de données, modèles et secrets sont exclus.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

VERSION = "0.1.0"
SAFE_FILES = (
    "server.py",
    "brain.py",
    "start_orion_termux.sh",
    "modules/security_gateway/gateway.py",
)
SAFE_DIRS = ("modules", "android-app")
HEALTH_URLS = {
    "orion_python": "http://127.0.0.1:8002/health",
    "qwen_local": "http://127.0.0.1:8080/health",
}
EXCLUDED_NAMES = {
    ".git", "__pycache__", ".venv", "venv", "node_modules",
    "data", "models", "model", "secrets", "credentials",
}


def inside_root(root: Path, candidate: Path) -> bool:
    try:
        candidate.resolve(strict=False).relative_to(root.resolve())
        return True
    except (ValueError, OSError):
        return False


def file_info(root: Path, relative: str) -> dict:
    candidate = root / relative
    if not inside_root(root, candidate) or candidate.is_symlink():
        return {"path": relative, "status": "excluded"}
    if not candidate.is_file():
        return {"path": relative, "status": "absent"}
    try:
        digest = hashlib.sha256()
        size = 0
        with candidate.open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                size += len(chunk)
                digest.update(chunk)
        return {"path": relative, "status": "ok", "bytes": size,
                "sha256": digest.hexdigest()}
    except OSError as exc:
        return {"path": relative, "status": "unreadable",
                "error": type(exc).__name__}


def directory_info(root: Path, relative: str) -> dict:
    directory = root / relative
    if not inside_root(root, directory) or directory.is_symlink():
        return {"path": relative, "status": "excluded"}
    if not directory.is_dir():
        return {"path": relative, "status": "absent"}
    count = 0
    try:
        for current, dirs, files in os.walk(directory, followlinks=False):
            dirs[:] = [d for d in dirs if d not in EXCLUDED_NAMES
                       and not (Path(current) / d).is_symlink()]
            count += sum(1 for name in files
                         if name not in EXCLUDED_NAMES
                         and not (Path(current) / name).is_symlink())
            if count >= 10000:
                break
        return {"path": relative, "status": "ok",
                "visible_file_count": count}
    except OSError as exc:
        return {"path": relative, "status": "unreadable",
                "error": type(exc).__name__}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def health_check(url: str) -> dict:
    request = urllib.request.Request(url, headers={"User-Agent": "ORION-BRIDGE/0.1"})
    # Refuse les redirections : les sondes restent strictement sur loopback.
    opener = urllib.request.build_opener(NoRedirect)
    try:
        with opener.open(request, timeout=2.5) as response:
            body = response.read(4096)
            try:
                payload = json.loads(body.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                payload = {"response": "non_json"}
            # Ne restitue que quelques champs non sensibles.
            safe = {key: payload[key] for key in ("status", "server", "version", "engine")
                    if isinstance(payload, dict) and key in payload
                    and isinstance(payload[key], (str, int, float, bool))}
            return {"status": "reachable", "http_status": response.status,
                    "details": safe}
    except urllib.error.HTTPError as exc:
        return {"status": "http_error", "http_status": exc.code}
    except (urllib.error.URLError, TimeoutError, OSError):
        return {"status": "unreachable"}


def build_report(root: Path) -> dict:
    root = root.resolve(strict=True)
    if not root.is_dir():
        raise ValueError("Le chemin du projet doit être un dossier.")
    return {
        "bridge_version": VERSION,
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "project_root_name": root.name,
        "mode": "read_only",
        "files": [file_info(root, item) for item in SAFE_FILES],
        "directories": [directory_info(root, item) for item in SAFE_DIRS],
        "services": {name: health_check(url) for name, url in HEALTH_URLS.items()},
        "security": {
            "shell_commands_executed": False,
            "network_listener_opened": False,
            "secrets_or_database_read": False,
            "model_files_read": False,
        },
    }


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Diagnostic local et prudent d'un dossier ORION.")
    parser.add_argument("--root", default=".",
                        help="Dossier racine ORION (défaut : dossier courant)")
    parser.add_argument("--save-report", action="store_true",
                        help="Enregistrer le rapport dans bridge_reports/latest.json")
    args = parser.parse_args()
    root = Path(args.root).expanduser()
    try:
        report = build_report(root)
    except (OSError, ValueError) as exc:
        print(json.dumps({"error": str(exc)}, ensure_ascii=False), file=sys.stderr)
        return 2

    output = json.dumps(report, ensure_ascii=False, indent=2)
    if args.save_report:
        destination_dir = root.resolve() / "bridge_reports"
        destination_dir.mkdir(mode=0o700, exist_ok=True)
        destination = destination_dir / "latest.json"
        if destination.is_symlink() or not inside_root(root.resolve(), destination):
            print("Destination de rapport refusée.", file=sys.stderr)
            return 2
        destination.write_text(output + "\n", encoding="utf-8")
        try:
            destination.chmod(0o600)
        except OSError:
            pass
        print(f"Rapport enregistré : bridge_reports/latest.json")
    print(output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
