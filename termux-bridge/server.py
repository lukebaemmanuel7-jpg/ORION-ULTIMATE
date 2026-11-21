#!/usr/bin/env python3
"""ORION Bridge: API locale allowlist, sans shell arbitraire ni accès hors ORION_DATA."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import hashlib, json, os, secrets, threading, time, tempfile

HOST = "127.0.0.1"
PORT = 8765
HOME = Path.home()
DATA = Path(os.environ.get("ORION_DATA_PATH", str(HOME / "storage" / "shared" / "ORION_DATA"))).expanduser().resolve()
STATE = HOME / ".orion_bridge"
TOKEN_FILE = STATE / "token"
LOCK = threading.Lock()
TASKS = {}

STATE.mkdir(mode=0o700, parents=True, exist_ok=True)
if not TOKEN_FILE.exists():
    TOKEN_FILE.write_text(secrets.token_urlsafe(40), encoding="utf-8")
    TOKEN_FILE.chmod(0o600)
TOKEN = TOKEN_FILE.read_text(encoding="utf-8").strip()

def safe_dir(*parts):
    path = DATA.joinpath(*parts).resolve()
    if DATA not in path.parents and path != DATA:
        raise ValueError("path escape")
    path.mkdir(parents=True, exist_ok=True)
    return path

def send_json(handler, status, obj):
    body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
    handler.send_response(status)
    handler.send_header("Content-Type", "application/json; charset=utf-8")
    handler.send_header("Content-Length", str(len(body)))
    handler.send_header("Cache-Control", "no-store")
    handler.end_headers()
    handler.wfile.write(body)

class Handler(BaseHTTPRequestHandler):
    server_version = "ORION-Bridge/1.0"

    def setup(self):
        super().setup()
        self.connection.settimeout(10)

    def log_message(self, fmt, *args):
        # Ne jamais journaliser en-têtes ni jetons.
        print("ORION Bridge:", fmt % args)

    def authorized(self):
        return secrets.compare_digest(self.headers.get("Authorization", ""), "Bearer " + TOKEN)

    def read_body(self):
        content_type = self.headers.get("Content-Type", "").split(";", 1)[0].strip().lower()
        if content_type != "application/json":
            raise ValueError("application/json required")
        raw_size = self.headers.get("Content-Length", "")
        if not raw_size.isdigit():
            raise ValueError("invalid content length")
        size = int(raw_size)
        if size < 1 or size > 1_000_000:
            raise ValueError("invalid request size")
        raw = self.rfile.read(size)
        if len(raw) != size:
            raise ValueError("incomplete request body")
        payload = json.loads(raw.decode("utf-8"))
        if not isinstance(payload, dict):
            raise ValueError("JSON object required")
        return payload

    def do_GET(self):
        if self.path == "/v1/health":
            return send_json(self, 200, {"ok": True, "service": "orion-termux-bridge", "data_ready": DATA.is_dir()})
        if not self.authorized():
            return send_json(self, 401, {"error": "unauthorized"})
        if self.path == "/v1/capabilities":
            return send_json(self, 200, {"capabilities": ["health", "search", "knowledge.append", "tasks.check_data_vault", "tasks.rebuild_knowledge_index", "pairing.revoke"]})
        if self.path.startswith("/v1/tasks/"):
            task_id = self.path.rsplit("/", 1)[-1]
            return send_json(self, 200, TASKS.get(task_id, {"task_id": task_id, "status": "unknown"}))
        return send_json(self, 404, {"error": "not_found"})

    def do_POST(self):
        if not self.authorized():
            return send_json(self, 401, {"error": "unauthorized"})
        try:
            data = self.read_body()
            if self.path == "/v1/pairing/revoke":
                if data.get("confirm") is not True:
                    return send_json(self, 400, {"error": "explicit_confirmation_required"})
                replacement = secrets.token_urlsafe(40)
                tmp_token = TOKEN_FILE.with_suffix(".tmp")
                tmp_token.write_text(replacement, encoding="utf-8")
                tmp_token.chmod(0o600)
                os.replace(tmp_token, TOKEN_FILE)
                global TOKEN
                TOKEN = replacement
                return send_json(self, 200, {"revoked": True, "pairing_required": True})
            if self.path == "/v1/search":
                query = str(data.get("query", "")).strip().lower()
                if not query or len(query) > 240:
                    return send_json(self, 400, {"error": "invalid_query"})
                results = []
                root = safe_dir("knowledge")
                for file in list(root.rglob("*.json"))[:5000]:
                    try:
                        resolved = file.resolve(strict=True)
                        if root not in resolved.parents or not resolved.is_file() or file.is_symlink():
                            continue
                        item = json.loads(resolved.read_text(encoding="utf-8"))
                        content = str(item.get("content", ""))
                        title = str(item.get("title", ""))
                        if query in (title + " " + content).lower():
                            results.append({"title": title[:180], "content": content[:1200], "source": item.get("source")})
                            if len(results) >= 10: break
                    except Exception:
                        continue
                return send_json(self, 200, {"results": results})
            if self.path == "/v1/knowledge/append":
                title = str(data.get("title", "")).strip()[:180]
                category = str(data.get("category", "general")).lower()
                content = str(data.get("content", "")).strip()
                source = data.get("source")
                if not title or not content or len(content.encode("utf-8")) > 100_000:
                    return send_json(self, 400, {"error": "invalid_knowledge"})
                if not all(c.isalnum() or c in "_-" for c in category) or len(category) > 48:
                    return send_json(self, 400, {"error": "invalid_category"})
                folder = safe_dir("knowledge", category)
                digest = hashlib.sha256((title + content + str(source)).encode()).hexdigest()
                target = folder / (digest + ".json")
                payload = {"schema_version": 1, "id": digest, "title": title, "category": category,
                           "content": content, "source": source, "created_at": int(time.time() * 1000),
                           "sha256_content": hashlib.sha256(content.encode("utf-8")).hexdigest(),
                           "origin": "termux-bridge"}
                with LOCK:
                    if not target.exists():
                        # Fichier temporaire unique créé exclusivement dans le dossier autorisé.
                        fd, tmp_name = tempfile.mkstemp(prefix=".orion-", suffix=".tmp", dir=str(folder))
                        try:
                            with os.fdopen(fd, "w", encoding="utf-8") as tmp:
                                tmp.write(json.dumps(payload, ensure_ascii=False))
                                tmp.flush()
                                os.fsync(tmp.fileno())
                            os.replace(tmp_name, target)
                        finally:
                            try:
                                os.unlink(tmp_name)
                            except FileNotFoundError:
                                pass
                return send_json(self, 200, {"saved": True, "id": digest})
            if self.path == "/v1/tasks/execute":
                task_id = str(data.get("task_id", ""))
                if task_id not in ("check_data_vault", "rebuild_knowledge_index"):
                    return send_json(self, 403, {"error": "task_not_allowed"})
                task_result = {"task_id": task_id, "status": "completed"}
                if task_id == "check_data_vault":
                    task_result["data_ready"] = DATA.is_dir()
                    task_result["top_level_items"] = len(list(DATA.iterdir())) if DATA.is_dir() else 0
                else:
                    # Reconstruit réellement un index portable borné dans ORION_DATA/indexes.
                    knowledge_root = safe_dir("knowledge")
                    index_root = safe_dir("indexes", "termux")
                    rows = []
                    for file in list(knowledge_root.rglob("*.json"))[:5000]:
                        try:
                            resolved = file.resolve(strict=True)
                            if knowledge_root not in resolved.parents or not resolved.is_file():
                                continue
                            item = json.loads(resolved.read_text(encoding="utf-8"))
                            title = str(item.get("title", ""))[:180]
                            content = str(item.get("content", ""))[:4000]
                            if title and content:
                                rows.append({"id": str(item.get("id", resolved.stem))[:80],
                                             "title": title, "content": content,
                                             "category": str(item.get("category", "general"))[:48]})
                        except Exception:
                            continue
                    payload = {"schema_version": 1, "generated_at": int(time.time() * 1000),
                               "entries": rows}
                    final_index = index_root / "knowledge-index.json"
                    fd, tmp_index = tempfile.mkstemp(prefix=".orion-index-", suffix=".tmp", dir=str(index_root))
                    try:
                        with os.fdopen(fd, "w", encoding="utf-8") as output:
                            output.write(json.dumps(payload, ensure_ascii=False))
                            output.flush()
                            os.fsync(output.fileno())
                        with LOCK:
                            os.replace(tmp_index, final_index)
                    finally:
                        try:
                            os.unlink(tmp_index)
                        except FileNotFoundError:
                            pass
                    task_result["files_seen"] = len(rows)
                    task_result["index_file"] = "indexes/termux/knowledge-index.json"
                TASKS[task_id] = task_result
                return send_json(self, 200, task_result)
            if self.path == "/v1/models/inspect":
                model_root = safe_dir("models", "gguf")
                models = []
                for path in list(model_root.glob("*.gguf"))[:200]:
                    try:
                        resolved = path.resolve(strict=True)
                        if path.is_symlink() or model_root not in resolved.parents or not resolved.is_file():
                            continue
                        models.append({"name": path.name[:180], "size": resolved.stat().st_size})
                    except OSError:
                        continue
                return send_json(self, 200, {"models": models[:100]})
            return send_json(self, 404, {"error": "not_found"})
        except Exception as exc:
            return send_json(self, 400, {"error": str(exc)[:180]})

class BoundedThreadingHTTPServer(ThreadingHTTPServer):
    """Limite le nombre de requêtes simultanées pour éviter l'épuisement des threads."""
    daemon_threads = True
    request_queue_size = 16
    MAX_WORKERS = 8

    def __init__(self, server_address, request_handler):
        self._worker_slots = threading.BoundedSemaphore(self.MAX_WORKERS)
        super().__init__(server_address, request_handler)

    def process_request(self, request, client_address):
        if not self._worker_slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except Exception:
            self._worker_slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self._worker_slots.release()


if __name__ == "__main__":
    if not DATA.is_dir():
        print("ORION_DATA introuvable. Connecte le stockage partagé et crée ORION_DATA.")
        raise SystemExit(2)
    print("ORION Bridge écoute uniquement sur 127.0.0.1:8765")
    print("Jeton d'appairage (à saisir dans ORION, ne le partage pas):", TOKEN)
    BoundedThreadingHTTPServer((HOST, PORT), Handler).serve_forever()
