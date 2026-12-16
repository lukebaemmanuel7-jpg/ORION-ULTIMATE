"""External, local-only status/stop/restart controls for the foreground Termux runtime.

The control path uses the existing private flock file. It never trusts the PID
alone: before sending SIGTERM it verifies the target's /proc command line points
to this repository's launcher. Restart replaces the controller process with a
new foreground ORION process; no hidden daemon is created.
"""
from __future__ import annotations

import fcntl
import json
import os
import signal
import stat
import sys
import time
from pathlib import Path


MAX_LOCK_BYTES = 8192
RESTART_ENV_KEYS = {
    "ORION_LLAMA_SERVER",
    "ORION_GGUF_MODEL_1_5B", "ORION_GGUF_SHA256_1_5B",
    "ORION_GGUF_MODEL_0_5B", "ORION_GGUF_SHA256_0_5B",
    "ORION_QWEN_CONTEXT_1_5B", "ORION_QWEN_THREADS_1_5B",
    "ORION_QWEN_CONTEXT_0_5B", "ORION_QWEN_THREADS_0_5B",
    "ORION_1_5B_MIN_AVAILABLE_MB", "ORION_1_5B_DOWNGRADE_MB",
    "ORION_1_5B_UPGRADE_MB", "ORION_QWEN_PORT",
    "ORION_DATA_ROOT", "ORION_ENABLE_PERSONAL_MEMORY",
}


def _lock_path(data_root: str | os.PathLike[str]) -> Path:
    root = Path(data_root).expanduser()
    if root.is_symlink():
        raise RuntimeError("La racine ORION ne peut pas être un lien symbolique.")
    data = root / "data"
    if data.is_symlink():
        raise RuntimeError("Le dossier data/ ne peut pas être un lien symbolique.")
    return data / ".orion-runtime.lock"


def _read_payload(fd: int) -> dict:
    raw = os.read(fd, MAX_LOCK_BYTES + 1)
    if len(raw) > MAX_LOCK_BYTES:
        raise RuntimeError("Métadonnées du runtime trop volumineuses.")
    try:
        payload = json.loads(raw.decode("utf-8"))
    except (UnicodeError, json.JSONDecodeError):
        raise RuntimeError("Métadonnées du runtime invalides; arrêt refusé.") from None
    if not isinstance(payload, dict):
        raise RuntimeError("Métadonnées du runtime invalides; arrêt refusé.")
    return payload


def _inspect(data_root: str | os.PathLike[str]):
    path = _lock_path(data_root)
    flags = os.O_RDWR | getattr(os, "O_NOFOLLOW", 0)
    try:
        fd = os.open(path, flags)
    except FileNotFoundError:
        return {"running": False, "pid": None, "payload": None}
    try:
        metadata = os.fstat(fd)
        if not stat.S_ISREG(metadata.st_mode):
            raise RuntimeError("Le verrou ORION n'est pas un fichier régulier.")
        if metadata.st_uid != os.getuid() or metadata.st_mode & 0o077:
            raise RuntimeError("Permissions du verrou ORION trop ouvertes; contrôle refusé.")
        payload = _read_payload(fd)
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            pid = payload.get("pid")
            if not isinstance(pid, int) or pid <= 1:
                raise RuntimeError("PID du runtime invalide; contrôle refusé.")
            return {"running": True, "pid": pid, "payload": payload}
        else:
            fcntl.flock(fd, fcntl.LOCK_UN)
            return {"running": False, "pid": None, "payload": payload}
    finally:
        os.close(fd)


def status(data_root: str | os.PathLike[str]) -> dict:
    state = _inspect(data_root)
    return {"state": "running" if state["running"] else "stopped", "pid": state["pid"]}


def _verified_process(pid: int, launcher: Path) -> bool:
    proc = Path("/proc") / str(pid) / "cmdline"
    try:
        parts = proc.read_bytes().split(b"\\0")
    except OSError:
        return False
    if len(parts) < 2 or not parts[1]:
        return False
    try:
        script_argument = Path(os.fsdecode(parts[1]))
        if not script_argument.is_absolute():
            process_cwd = (Path("/proc") / str(pid) / "cwd").resolve()
            script_argument = process_cwd / script_argument
        return script_argument.resolve() == launcher.resolve()
    except (OSError, RuntimeError, ValueError):
        return False


def stop(data_root: str | os.PathLike[str], *, timeout: float = 60.0) -> dict:
    if not 1.0 <= float(timeout) <= 90.0:
        raise ValueError("Délai d'arrêt hors limites.")
    state = _inspect(data_root)
    if not state["running"]:
        return {"state": "stopped", "pid": None, "already_stopped": True}
    pid = state["pid"]
    launcher = Path(__file__).resolve().with_name("start_orion_termux.py")
    if not _verified_process(pid, launcher):
        raise RuntimeError("Processus actif non authentifié via /proc; aucun signal envoyé.")
    try:
        os.kill(pid, signal.SIGTERM)
    except ProcessLookupError:
        pass
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        current = _inspect(data_root)
        if not current["running"]:
            return {"state": "stopped", "pid": pid, "already_stopped": False}
        time.sleep(0.2)
    raise TimeoutError("ORION n'a pas libéré son verrou dans le délai imparti.")


def restart(data_root: str | os.PathLike[str]) -> None:
    state = _inspect(data_root)
    if state.get("payload") is None:
        raise RuntimeError(
            "Aucun contexte de lancement ORION n'est enregistré; utilisez la commande start complète."
        )
    saved = state["payload"]
    if saved.get("restartable") is False:
        raise RuntimeError("Arguments de lancement trop volumineux: arrêt possible, redémarrage automatique refusé.")
    argv = saved.get("argv", [])
    environment = saved.get("environment", {})
    if not isinstance(argv, list) or not all(isinstance(value, str) for value in argv):
        raise RuntimeError("Arguments de redémarrage invalides; redémarrage refusé.")
    if not isinstance(environment, dict) or any(
        key not in RESTART_ENV_KEYS or not isinstance(value, str)
        for key, value in environment.items()
    ):
        raise RuntimeError("Environnement de redémarrage invalide; redémarrage refusé.")
    canonical_root = str(Path(data_root).expanduser().resolve())
    if "--data" in argv:
        index = argv.index("--data")
        if index + 1 >= len(argv) or str(Path(argv[index + 1]).expanduser().resolve()) != canonical_root:
            raise RuntimeError("La racine data/ mémorisée ne correspond pas à la demande.")
    else:
        argv = [*argv, "--data", canonical_root]
    if state["running"]:
        stop(data_root)
    env = os.environ.copy()
    env.update(environment)
    launcher = Path(__file__).resolve().with_name("start_orion_termux.py")
    os.execvpe(sys.executable, [sys.executable, str(launcher), *argv], env)
