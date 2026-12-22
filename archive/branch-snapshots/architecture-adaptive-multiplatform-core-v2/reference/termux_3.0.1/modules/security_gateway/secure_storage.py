"""Authenticated, atomic JSON storage for ORION private state files."""
from __future__ import annotations
import json, os, tempfile
from pathlib import Path
from .gateway import encrypt_text, decrypt_text

PREFIX = "ORION_JSON_2_8\n"


def read_json(path, default, context):
    target = Path(path)
    if not target.exists():
        return default
    try:
        raw = target.read_text(encoding="utf-8")
        if raw.startswith(PREFIX):
            raw = decrypt_text(raw[len(PREFIX):], ("orion-json:" + context).encode())
        value = json.loads(raw)
        # Transparently migrate legacy plaintext on first successful read.
        if not target.read_text(encoding="utf-8").startswith(PREFIX):
            backup = target.with_suffix(target.suffix + ".pre-encryption.bak")
            if not backup.exists():
                # Keep a recoverable backup, but never leave the migrated copy in plaintext.
                write_json(backup, value, context + ":pre-encryption-backup")
            write_json(target, value, context)
        return value
    except (OSError, ValueError, TypeError, json.JSONDecodeError):
        # Never overwrite a file that failed authentication/decryption.
        raise


def write_json(path, value, context):
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    plaintext = json.dumps(value, ensure_ascii=False, indent=4)
    payload = PREFIX + encrypt_text(plaintext, ("orion-json:" + context).encode())
    fd, temp_name = tempfile.mkstemp(prefix=target.name + ".", suffix=".tmp", dir=str(target.parent))
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as stream:
            stream.write(payload)
            stream.flush()
            os.fsync(stream.fileno())
        os.chmod(temp_name, 0o600)
        os.replace(temp_name, target)
        try: os.chmod(target, 0o600)
        except OSError: pass
    finally:
        if os.path.exists(temp_name):
            os.unlink(temp_name)
