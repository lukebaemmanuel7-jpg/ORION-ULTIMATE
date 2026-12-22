"""ORION ULTIMATE 3.0 Termux API: local-only, authenticated, optional TLS."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json, logging, os, ssl, uuid, time
from brain import repondre
from modules.memory_core.integration import memoriser_conversation
from modules.security_gateway import authenticate, ensure_bootstrap_user, health as security_health, issue_token, revoke_token, verify_token
from modules.task_engine.engine import planifier, confirmer, lister, health as task_health

HOST = os.environ.get("ORION_HOST", "127.0.0.1")
PORT = int(os.environ.get("ORION_PORT", "8001"))
MAX_BODY = 65536
TLS_CERT, TLS_KEY = os.environ.get("ORION_TLS_CERT"), os.environ.get("ORION_TLS_KEY")
logging.basicConfig(level=logging.INFO, format="[ORION] %(asctime)s %(levelname)s %(message)s")

class OrionServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

class Handler(BaseHTTPRequestHandler):
    server_version = "ORION/3.0"
    def setup(self):
        self.request_id = uuid.uuid4().hex
        super().setup()
    def send_json(self, status, data):
        body = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Request-ID", self.request_id)
        self.end_headers()
        if status not in (204, 304):
            try:
                self.wfile.write(body)
                self.wfile.flush()
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                logging.info("Client déconnecté avant réception complète [%s]", self.request_id)
    def read_json(self):
        try: size = int(self.headers.get("Content-Length", "0"))
        except ValueError: raise ValueError("Longueur HTTP invalide")
        if size < 1 or size > MAX_BODY: raise OverflowError("Taille de requête invalide")
        obj = json.loads(self.rfile.read(size).decode("utf-8"))
        if not isinstance(obj, dict): raise ValueError("Objet JSON attendu")
        return obj
    def identity(self):
        header = self.headers.get("Authorization", "")
        return verify_token(header[7:].strip()) if header.startswith("Bearer ") else None
    def require_auth(self):
        ident = self.identity()
        if not ident: self.send_json(401, {"error":"Authentification requise", "code":"AUTH_REQUIRED"})
        return ident
    def do_GET(self):
        if self.path == "/health":
            self.send_json(200, {"status":"online", "server":"ORION Termux", "version":"3.0.0", "engine":"brain.py -> Qwen local API (127.0.0.1:8080)", "security":security_health(), "tasks":task_health()}); return
        if self.path == "/auth/me":
            ident = self.require_auth()
            if ident: self.send_json(200, {"username":ident["sub"], "expires_at":ident["exp"]})
            return
        if self.path == "/tasks":
            if not self.require_auth(): return
            self.send_json(200, lister()); return
        self.send_json(404, {"error":"Route introuvable"})
    def do_POST(self):
        started = time.perf_counter()
        try:
            if self.path == "/auth/login":
                data = self.read_json()
                if not authenticate(data.get("username"), data.get("password")):
                    logging.warning("Échec authentification [%s]", self.request_id)
                    self.send_json(401, {"error":"Identifiants incorrects", "code":"INVALID_CREDENTIALS"}); return
                token = issue_token(data["username"])
                self.send_json(200, {"access_token":token, "token_type":"Bearer", "expires_in":3600}); return
            if self.path == "/auth/logout":
                ident = self.require_auth()
                if ident: revoke_token(ident); self.send_json(200, {"status":"session_revoked"})
                return
            if not self.require_auth(): return
            data = self.read_json()
            if self.path == "/chat":
                msg = data.get("message")
                if not isinstance(msg, str) or not msg.strip(): self.send_json(400, {"error":"Message invalide"}); return
                if len(msg) > 10000: self.send_json(413, {"error":"Message trop long"}); return
                answer = str(repondre(msg.strip()))
                try: memoriser_conversation(msg.strip(), answer)
                except Exception: logging.exception("Mémorisation conversation impossible")
                elapsed_ms = round((time.perf_counter() - started) * 1000)
                logging.info("Chat terminé [%s] en %d ms", self.request_id, elapsed_ms)
                self.send_json(200, {"reply":answer, "status":"success"}); return
            if self.path == "/tasks/plan": self.send_json(200, planifier(data.get("request", ""))); return
            if self.path == "/tasks/confirm": self.send_json(200, confirmer(data.get("task_id", ""), data.get("step"), data.get("confirmed") is True)); return
            self.send_json(404, {"error":"Route introuvable"})
        except OverflowError as exc: self.send_json(413, {"error":str(exc)})
        except (ValueError, UnicodeDecodeError, json.JSONDecodeError) as exc: self.send_json(400, {"error":str(exc)})
        except Exception:
            logging.exception("Erreur API ORION [%s]", self.request_id)
            self.send_json(500, {"error":"Erreur interne ORION"})
    def log_message(self, fmt, *args): logging.info("%s %s", self.address_string(), self.command)

def build_server():
    ensure_bootstrap_user()
    if not security_health()["users"]: raise RuntimeError("Compte absent : définir ORION_ADMIN_PASSWORD (12 caractères minimum) au premier démarrage.")
    if HOST not in ("127.0.0.1", "localhost", "::1") and not (TLS_CERT and TLS_KEY): raise RuntimeError("Écoute non locale refusée sans TLS.")
    httpd = OrionServer((HOST, PORT), Handler)
    if TLS_CERT or TLS_KEY:
        if not (TLS_CERT and TLS_KEY): raise RuntimeError("Certificat et clé TLS doivent être fournis ensemble.")
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); ctx.minimum_version = ssl.TLSVersion.TLSv1_2
        ctx.load_cert_chain(TLS_CERT, TLS_KEY); httpd.socket = ctx.wrap_socket(httpd.socket, server_side=True)
    return httpd

if __name__ == "__main__":
    server = build_server(); logging.info("ORION 3.0 prêt sur %s:%s", HOST, PORT)
    try: server.serve_forever()
    except KeyboardInterrupt: pass
    finally: server.server_close()
