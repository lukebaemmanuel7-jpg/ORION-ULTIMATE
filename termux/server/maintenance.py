"""Maintenance périodique ORION : index documentaire et veille Web contrôlée.

La collecte est limitée aux dossiers explicitement configurés et aux résumés
retournés par la recherche Web. Aucun contenu de page arbitraire n'est aspiré.
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

from modules.documents.gestionnaire import importer as importer_document  # noqa: E402
from modules.knowledge_store import enregistrer as save_knowledge  # noqa: E402
from modules.online_services import rechercher_web  # noqa: E402
from modules.paths import DATA_ROOT  # noqa: E402

STATE_DIR = DATA_ROOT / "maintenance"
STATE_FILE = STATE_DIR / "state.json"
ALLOWED_EXTENSIONS = {".pdf", ".docx", ".txt", ".html", ".htm", ".csv"}
MAX_FILES_PER_RUN = 40
MAX_FILE_BYTES = 20 * 1024 * 1024
MAX_DEPTH = 3
POLL_SECONDS = 6 * 60 * 60


def _topics() -> list[str]:
    raw = os.environ.get(
        "ORION_WEEKLY_RESEARCH_TOPICS",
        "intelligence artificielle;Android;cybersécurité défensive",
    )
    result = []
    for item in raw.split(";"):
        topic = item.strip()
        if 2 <= len(topic) <= 120 and topic not in result:
            result.append(topic)
    return result[:5]


def _scan_roots() -> list[Path]:
    raw = os.environ.get(
        "ORION_SCAN_DIRS",
        str(Path.home() / "storage" / "shared" / "Documents"),
    )
    roots = []
    home = Path.home().resolve()
    shared = (Path.home() / "storage" / "shared")
    try:
        allowed_roots = [home, shared.resolve(strict=True)]
    except OSError:
        allowed_roots = [home]
    for item in raw.split(os.pathsep):
        if not item.strip():
            continue
        candidate = Path(item.strip()).expanduser()
        try:
            resolved = candidate.resolve(strict=True)
            if not any(resolved == allowed or allowed in resolved.parents for allowed in allowed_roots):
                raise ValueError("outside allowed roots")
        except (OSError, ValueError):
            print("[ORION-MAINT] Dossier ignoré (hors HOME ou absent).", flush=True)
            continue
        if resolved in allowed_roots or not resolved.is_dir() or resolved in roots:
            continue
        roots.append(resolved)
    return roots[:5]


def _iter_documents(roots: list[Path]):
    count = 0
    for root in roots:
        for current, dirs, files in os.walk(root, followlinks=False):
            current_path = Path(current)
            try:
                depth = len(current_path.relative_to(root).parts)
            except ValueError:
                dirs[:] = []
                continue
            dirs[:] = [
                name for name in dirs
                if not name.startswith(".")
                and not (current_path / name).is_symlink()
                and depth < MAX_DEPTH
            ]
            for name in sorted(files):
                path = current_path / name
                if name.startswith(".") or path.is_symlink():
                    continue
                if path.suffix.lower() not in ALLOWED_EXTENSIONS:
                    continue
                try:
                    if not path.is_file() or path.stat().st_size > MAX_FILE_BYTES:
                        continue
                except OSError:
                    continue
                yield path
                count += 1
                if count >= MAX_FILES_PER_RUN:
                    return


def scan_documents() -> dict:
    roots = _scan_roots()
    if not roots:
        return {"scanned": 0, "imported": 0, "errors": 0, "reason": "no_allowed_directory"}
    scanned = imported = errors = 0
    for path in _iter_documents(roots):
        scanned += 1
        try:
            result = importer_document(str(path))
            if result.get("succes"):
                imported += 1
            elif "doublon" not in str(result.get("message", "")).lower():
                errors += 1
        except Exception as exc:
            errors += 1
            print(f"[ORION-MAINT] Import ignoré ({type(exc).__name__}).", flush=True)
    return {"scanned": scanned, "imported": imported, "errors": errors}


def collect_web_knowledge() -> dict:
    topics = _topics()
    saved = errors = 0
    for topic in topics:
        try:
            results = rechercher_web(topic, 4)
            for item in results:
                title = str(item.get("title", "")).strip()[:160]
                url = str(item.get("url", "")).strip()
                snippet = str(item.get("snippet", "")).strip()
                if not title or len(snippet) < 20 or not url.startswith(("https://", "http://")):
                    continue
                content = (
                    f"Résumé issu des résultats de recherche Web pour : {topic}.\n"
                    f"{snippet}\n\nCette référence doit être vérifiée auprès de sa source."
                )[:20000]
                result = save_knowledge(title, content, url)
                if result.get("status") == "success":
                    saved += 1
        except Exception as exc:
            errors += 1
            print(f"[ORION-MAINT] Veille Web indisponible ({type(exc).__name__}).", flush=True)
    return {"topics": len(topics), "saved": saved, "errors": errors}


def _load_state() -> dict:
    try:
        value = json.loads(STATE_FILE.read_text(encoding="utf-8"))
        return value if isinstance(value, dict) else {}
    except (OSError, ValueError, TypeError):
        return {}


def _save_state(value: dict) -> None:
    STATE_DIR.mkdir(parents=True, exist_ok=True, mode=0o700)
    try:
        os.chmod(STATE_DIR, 0o700)
    except OSError:
        pass
    temporary = STATE_FILE.with_suffix(".tmp")
    temporary.write_text(json.dumps(value, ensure_ascii=False), encoding="utf-8")
    try:
        os.chmod(temporary, 0o600)
    except OSError:
        pass
    os.replace(temporary, STATE_FILE)
    try:
        os.chmod(STATE_FILE, 0o600)
    except OSError:
        pass


def run_if_due(force: bool = False) -> dict:
    now = datetime.now(timezone.utc)
    state = _load_state()
    last_raw = state.get("last_attempt")
    due = force or not isinstance(last_raw, str)
    if not due:
        try:
            last = datetime.fromisoformat(last_raw)
            if last.tzinfo is None:
                last = last.replace(tzinfo=timezone.utc)
            interval = max(1, min(int(os.environ.get("ORION_MAINTENANCE_INTERVAL_DAYS", "7")), 30))
            due = now - last.astimezone(timezone.utc) >= timedelta(days=interval)
        except (ValueError, TypeError):
            due = True
    if not due:
        return {"status": "not_due", "last_attempt": last_raw}

    documents = scan_documents()
    web = collect_web_knowledge()
    state = {
        "last_attempt": now.isoformat(),
        "documents": documents,
        "web": web,
        "version": 1,
    }
    if documents.get("errors", 0) == 0 and web.get("errors", 0) == 0:
        state["last_success"] = now.isoformat()
    _save_state(state)
    print(
        "[ORION-MAINT] Cycle terminé : "
        f"{documents.get('imported', 0)} document(s) importé(s), "
        f"{web.get('saved', 0)} référence(s) Web enregistrée(s).",
        flush=True,
    )
    return {"status": "completed", "documents": documents, "web": web}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--once", action="store_true", help="Exécute un cycle puis quitte.")
    parser.add_argument("--force", action="store_true", help="Force un cycle immédiat.")
    args = parser.parse_args()
    if args.once:
        run_if_due(force=args.force)
        return
    print("[ORION-MAINT] Veille périodique active (vérification toutes les 6 h).", flush=True)
    while True:
        try:
            run_if_due()
        except Exception as exc:
            print(f"[ORION-MAINT] Cycle interrompu ({type(exc).__name__}).", flush=True)
        time.sleep(POLL_SECONDS)


if __name__ == "__main__":
    main()
