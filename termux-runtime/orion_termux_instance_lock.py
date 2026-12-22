"""Single-instance Termux runtime lock with automatic stale-lock recovery.

The kernel releases flock ownership when a process exits or is killed. The lock
file is intentionally retained; its PID text is diagnostic, not ownership proof.
"""
from __future__ import annotations

import fcntl
import json
import os
import stat
import sys
import time
from pathlib import Path


class OrionTermuxInstanceLock:
    def __init__(self, data_container: str | os.PathLike[str]):
        root = Path(data_container).expanduser()
        if root.is_symlink():
            raise ValueError("La racine ORION ne peut pas être un lien symbolique.")
        root.mkdir(parents=True, exist_ok=True, mode=0o700)
        if root.is_symlink() or not root.is_dir():
            raise ValueError("Racine ORION invalide.")
        os.chmod(root, 0o700)
        data = root / "data"
        if data.is_symlink():
            raise ValueError("Le dossier data/ ne peut pas être un lien symbolique.")
        data.mkdir(mode=0o700, exist_ok=True)
        if data.is_symlink() or not data.is_dir():
            raise ValueError("Dossier data/ invalide.")
        os.chmod(data, 0o700)
        self.path = data / ".orion-runtime.lock"
        flags = os.O_CREAT | os.O_RDWR | getattr(os, "O_NOFOLLOW", 0)
        self._fd = os.open(self.path, flags, 0o600)
        try:
            if not stat.S_ISREG(os.fstat(self._fd).st_mode):
                raise ValueError("Le verrou ORION n'est pas un fichier régulier.")
            os.fchmod(self._fd, 0o600)
            try:
                fcntl.flock(self._fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError as exc:
                os.close(self._fd)
                self._fd = -1
                raise RuntimeError("Une session ORION est déjà active.") from exc
            restart_env_keys = (
                "ORION_LLAMA_SERVER",
                "ORION_GGUF_MODEL_1_5B", "ORION_GGUF_SHA256_1_5B",
                "ORION_GGUF_MODEL_0_5B", "ORION_GGUF_SHA256_0_5B",
                "ORION_QWEN_CONTEXT_1_5B", "ORION_QWEN_THREADS_1_5B",
                "ORION_QWEN_CONTEXT_0_5B", "ORION_QWEN_THREADS_0_5B",
                "ORION_1_5B_MIN_AVAILABLE_MB", "ORION_1_5B_DOWNGRADE_MB",
                "ORION_1_5B_UPGRADE_MB", "ORION_QWEN_PORT",
                "ORION_DATA_ROOT", "ORION_ENABLE_PERSONAL_MEMORY",
            )
            launch_argv = [str(value) for value in sys.argv[1:]]
            payload = json.dumps({
                "pid": os.getpid(),
                "started_at": int(time.time()),
                "argv": launch_argv,
                "restartable": True,
                "environment": {key: os.environ[key] for key in restart_env_keys if key in os.environ},
            }, ensure_ascii=True, separators=(",", ":")) + "\n"
            if len(payload.encode("utf-8")) > 8192:
                payload = json.dumps({
                    "pid": os.getpid(), "started_at": int(time.time()),
                    "argv": [], "restartable": False, "environment": {},
                }, separators=(",", ":")) + "\n"
            os.ftruncate(self._fd, 0)
            os.lseek(self._fd, 0, os.SEEK_SET)
            remaining = memoryview(payload.encode("utf-8"))
            while remaining:
                written = os.write(self._fd, remaining)
                if written <= 0:
                    raise OSError("écriture incomplète du verrou ORION")
                remaining = remaining[written:]
            os.fsync(self._fd)
        except Exception:
            if self._fd >= 0:
                os.close(self._fd)
                self._fd = -1
            raise

    @property
    def acquired(self) -> bool:
        return self._fd >= 0

    def release(self) -> None:
        fd, self._fd = self._fd, -1
        if fd < 0:
            return
        try:
            fcntl.flock(fd, fcntl.LOCK_UN)
        finally:
            os.close(fd)

    def __enter__(self):
        return self

    def __exit__(self, _type, _value, _traceback):
        self.release()
