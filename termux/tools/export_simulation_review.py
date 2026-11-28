#!/usr/bin/env python3
"""Export code-only review archive for ~/ORION_SIMULATION.

Excludes private data, databases, credentials, models, logs, backups and build
outputs. This script reads the source tree and writes only a review ZIP.
"""
from __future__ import annotations

import hashlib
import os
import re
import sys
import zipfile
from datetime import datetime, timezone
from pathlib import Path

HOME = Path.home()
PROJECT = Path(sys.argv[1]).expanduser() if len(sys.argv) > 1 else HOME / "ORION_SIMULATION"
OUTDIR = HOME / "storage" / "downloads"
if not OUTDIR.is_dir():
    OUTDIR = HOME
OUTPUT = OUTDIR / "ORION_SIMULATION_CODE_REVIEW.zip"

EXCLUDED_DIRS = {
    ".git", ".venv", "venv", "__pycache__", "node_modules", "build", "dist",
    "data", "database", "databases", "memory", "memories", "backups",
    "bridge_reports", "logs", "models", "model", "cache", ".gradle",
    ".idea", "runtime", "tmp", "temp",
}
ALLOWED = {
    ".py", ".sh", ".md", ".txt", ".xml", ".kts", ".gradle", ".yaml", ".yml",
    ".toml", ".ini", ".cfg", ".properties", ".html", ".css", ".js", ".java",
    ".kt", ".c", ".h", ".cpp", ".hpp", ".cmake",
}
SENSITIVE_NAMES = {
    ".env", ".env.local", ".env.production", "secrets.json", "credentials.json",
    "users.sqlite3", "control.token", "bridge.token", "relay.token", "id_rsa",
    "id_ed25519",
}
SECRET_PATTERNS = [
    re.compile(r'''(?i)\b(?:api[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|token|secret|password|passwd|private[_-]?key|authorization|bearer)\b\s*[:=]\s*["'][^"']{8,}["']'''),
    re.compile(r'''-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----'''),
]

def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()

def main() -> int:
    if not PROJECT.is_dir():
        print("Dossier introuvable :", PROJECT)
        print("Aucun fichier modifié.")
        return 2

    included = []
    omitted_sensitive = []
    omitted_other = []
    for root, dirs, files in os.walk(PROJECT, followlinks=False):
        dirs[:] = sorted(d for d in dirs if d not in EXCLUDED_DIRS and not d.startswith("."))
        for name in sorted(files):
            path = Path(root) / name
            rel = path.relative_to(PROJECT)
            sensitive_name = re.search(
                r"(?i)(?:^|[._-])(secret|credential|token|password|passwd|private[_-]?key)(?:[._-]|$)",
                name,
            )
            if path.is_symlink() or name.lower() in SENSITIVE_NAMES or sensitive_name or path.suffix.lower() not in ALLOWED:
                omitted_other.append(str(rel))
                continue
            try:
                data = path.read_bytes()
            except OSError:
                omitted_other.append(str(rel))
                continue
            if len(data) > 2 * 1024 * 1024:
                omitted_other.append(str(rel))
                continue
            try:
                text = data.decode("utf-8")
            except UnicodeDecodeError:
                omitted_other.append(str(rel))
                continue
            if any(pattern.search(text) for pattern in SECRET_PATTERNS):
                omitted_sensitive.append(str(rel))
                continue
            included.append((str(rel), data))

    manifest = [
        "ORION_SIMULATION code review export",
        "Created UTC: " + datetime.now(timezone.utc).isoformat(),
        "Source: " + str(PROJECT),
        "Included files: " + str(len(included)),
        "Excluded sensitive-pattern files: " + str(len(omitted_sensitive)),
        "Excluded non-source/filtered files: " + str(len(omitted_other)),
        "",
        "SHA256  PATH",
    ]
    manifest.extend(f"{sha256(data)}  {name}" for name, data in included)

    OUTDIR.mkdir(parents=True, exist_ok=True)
    temp = OUTPUT.with_suffix(".zip.tmp")
    with zipfile.ZipFile(temp, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        for name, data in included:
            archive.writestr("ORION_SIMULATION/" + name, data)
        archive.writestr("AUDIT_MANIFEST.txt", "\n".join(manifest) + "\n")
    temp.replace(OUTPUT)
    print("Archive créée :", OUTPUT)
    print("Fichiers de code inclus :", len(included))
    print("Fichiers écartés pour motifs sensibles :", len(omitted_sensitive))
    print("Autres fichiers écartés :", len(omitted_other))
    print("Les bases de données, mémoires et secrets ne sont pas exportés.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
