"""Serveur local ORION : surface HTTP minimale, limitée à localhost."""
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit
import json, os, base64, re, socket

from brain import repondre
from modules.knowledge import statistiques
from modules.projets import charger as charger_projets
from modules.taches import creer as creer_tache, lister as lister_taches, terminer as terminer_tache, annuler as annuler_tache
from modules.documents.gestionnaire import importer as importer_document, afficher_documents
from modules.appareils_android import capacites as capacites_android, information as info_android
from modules.rappels import demarrer as demarrer_rappels
from modules.securite_serveur import host_is_loopback, origin_is_same_local, public_filename, RateLimiter
from modules.core.diagnostics import rapport as diagnostic_core
from modules.studio.preferences import lire as lire_preferences, enregistrer as enregistrer_preferences
from modules.connect.registre import lister as lister_appareils, enregistrer as enregistrer_appareil, retirer as retirer_appareil

BASE = Path(__file__).resolve().parent
HOST = os.environ.get("ORION_HOST", "127.0.0.1")
PORT = int(os.environ.get("ORION_PORT", "8001"))
MAX_BODY = 16_000
LIMITER = RateLimiter(limit=60, window_seconds=60)


class OrionHTTPServer(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 16
    allow_reuse_address = False


class OrionHandler(SimpleHTTPRequestHandler):
    server_version = "ORION"
    sys_version = ""

    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=str(BASE), **kwargs)

    def setup(self):
        super().setup()
        self.connection.settimeout(15)

    def version_string(self):
        return "ORION"

    def end_headers(self):
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
        self.send_header("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'")
        super().end_headers()

    def _json(self, status, payload):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def _request_allowed(self):
        if not host_is_loopback(self.headers.get("Host", ""), PORT):
            self._json(403, {"error": "Hôte refusé. ORION est limité à localhost."})
            return False
        if not origin_is_same_local(self.headers.get("Origin"), PORT):
            self._json(403, {"error": "Origine refusée."})
            return False
        if not LIMITER.allow(self.client_address[0]):
            self._json(429, {"error": "Trop de requêtes. Réessaie dans une minute."})
            return False
        return True

    def do_GET(self):
        if not self._request_allowed():
            return
        route = urlsplit(self.path).path
        if route == "/api/status":
            from modules.ia_locale import disponible
            try: ia = bool(disponible())
            except Exception: ia = False
            self._json(200, {"name": "ORION", "version": "2.4.0", "status": "online", "local_ai": ia, "knowledge": statistiques()})
            return
        if route == "/api/core":
            self._json(200, diagnostic_core()); return
        if route == "/api/studio/preferences":
            self._json(200, lire_preferences()); return
        if route == "/api/connect/devices":
            self._json(200, {"devices": lister_appareils(), "remote_control_enabled": False}); return
        if route == "/api/projects":
            self._json(200, charger_projets()); return
        if route == "/api/tasks":
            self._json(200, {"tasks": lister_taches()}); return
        if route == "/api/books":
            self._json(200, {"documents": afficher_documents()}); return
        if route == "/api/devices":
            self._json(200, {"platform": "android-termux", "capabilities": capacites_android()}); return
        filename = public_filename(self.path)
        if filename is None:
            self._json(404, {"error": "Ressource introuvable."}); return
        target = BASE / filename
        if not target.is_file() or target.is_symlink():
            self._json(404, {"error": "Ressource introuvable."}); return
        content_type = {
            ".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8",
            ".css": "text/css; charset=utf-8", ".json": "application/manifest+json",
            ".webmanifest": "application/manifest+json",
        }.get(target.suffix, "application/octet-stream")
        body = target.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-cache" if filename == "index.html" else "public, max-age=300")
        self.end_headers()
        if self.command != "HEAD": self.wfile.write(body)

    def do_HEAD(self):
        self.do_GET()

    def do_OPTIONS(self):
        self._json(405, {"error": "Méthode non autorisée."})

    def do_TRACE(self):
        self._json(405, {"error": "Méthode non autorisée."})

    def do_POST(self):
        if not self._request_allowed():
            return
        route = urlsplit(self.path).path
        if route not in ("/api/chat", "/chat", "/api/tasks", "/api/books/import", "/api/devices/info", "/api/studio/preferences", "/api/connect/devices"):
            self._json(404, {"error": "Route inconnue."}); return
        if self.headers.get("Transfer-Encoding"):
            self._json(400, {"error": "Encodage de transfert non accepté."}); return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            limite = 28_000_000 if route == "/api/books/import" else MAX_BODY
            if length <= 0 or length > limite:
                self._json(413, {"error": "Taille de requête invalide ou trop importante."}); return
            raw = self.rfile.read(length)
            if len(raw) != length:
                self._json(400, {"error": "Corps de requête incomplet."}); return
            data = json.loads(raw.decode("utf-8"))
            if not isinstance(data, dict): raise ValueError("Le corps doit être un objet JSON.")
            if route == "/api/studio/preferences":
                try:
                    resultat = enregistrer_preferences(data)
                except ValueError as exc:
                    self._json(400, {"error": str(exc)}); return
                self._json(200, {"preferences": resultat}); return
            if route == "/api/connect/devices":
                action = data.get("action", "register")
                if action == "register":
                    try:
                        item = enregistrer_appareil(data.get("name"), data.get("type"), data.get("capabilities", ["statut"]))
                    except ValueError as exc:
                        self._json(400, {"error": str(exc)}); return
                    self._json(201, {"device": item, "notice": "Appareil inscrit comme fiche locale uniquement : aucun accès distant n'est activé."}); return
                if action == "remove":
                    ok = retirer_appareil(data.get("id"))
                    self._json(200 if ok else 404, {"success": ok}); return
                self._json(400, {"error": "Action d'appareil inconnue."}); return
            if route == "/api/tasks":
                action = data.get("action")
                if action == "create":
                    item = creer_tache(data.get("title", ""), data.get("details", ""), data.get("due_at"))
                    self._json(201, {"task": item}); return
                if action == "complete":
                    ok = terminer_tache(data.get("id")); self._json(200 if ok else 404, {"success": ok}); return
                if action == "cancel":
                    ok = annuler_tache(data.get("id")); self._json(200 if ok else 404, {"success": ok}); return
                self._json(400, {"error": "Action de tâche inconnue."}); return
            if route == "/api/books/import":
                filename = str(data.get("filename", "document.pdf"))
                if not re.fullmatch(r"[A-Za-z0-9À-ÿ _().-]{1,120}\.(pdf|docx|txt|html|htm|csv)", filename, re.I):
                    self._json(400, {"error": "Nom ou format de fichier refusé."}); return
                encoded = data.get("content_base64", "")
                if not isinstance(encoded, str) or len(encoded) > 28_000_000:
                    self._json(413, {"error": "Fichier trop volumineux."}); return
                try: contenu = base64.b64decode(encoded, validate=True)
                except (ValueError, base64.binascii.Error):
                    self._json(400, {"error": "Contenu Base64 invalide."}); return
                if not contenu or len(contenu) > 20 * 1024 * 1024:
                    self._json(413, {"error": "Taille du document invalide (maximum 20 Mo)."}); return
                dossier = BASE / "data" / "documents" / "originaux"
                dossier.mkdir(parents=True, exist_ok=True)
                cible = dossier / filename
                if cible.exists():
                    import hashlib
                    cible = dossier / (hashlib.sha256(contenu).hexdigest()[:10] + "_" + filename)
                cible.write_bytes(contenu)
                resultat = importer_document(str(cible))
                self._json(200 if resultat.get("succes") else 422, resultat); return
            if route == "/api/devices/info":
                nom = data.get("name", "termux-battery-status")
                try: resultat = info_android(nom)
                except ValueError as exc: self._json(400, {"error": str(exc)}); return
                self._json(200, resultat); return
            message = data.get("message", "")
            if not isinstance(message, str): raise ValueError("Le message doit être du texte.")
            message = message.strip()
            if not message: raise ValueError("Message vide.")
            if len(message) > 8000: raise ValueError("Message trop long (maximum 8000 caractères).")
            reply = repondre(message)
            self._json(200, {"reply": reply})
        except (UnicodeDecodeError, json.JSONDecodeError, ValueError) as exc:
            self._json(400, {"error": str(exc)})
        except (BrokenPipeError, ConnectionResetError):
            return
        except Exception:
            self._json(500, {"error": "Erreur interne ORION. Consulte les journaux locaux pour le diagnostic."})

    def log_message(self, fmt, *args):
        print("[ORION]", fmt % args)


if __name__ == "__main__":
    if HOST not in ("127.0.0.1", "localhost") or not (1024 <= PORT <= 65535):
        raise SystemExit("Sécurité : ORION doit rester lié à localhost sur un port valide.")
    demarrer_rappels()
    server = OrionHTTPServer((HOST, PORT), OrionHandler)
    print(f"ORION 2.4.0 actif : http://{HOST}:{PORT}")
    print("Serveur local uniquement — Ctrl+C pour arrêter.")
    try: server.serve_forever()
    except KeyboardInterrupt: print("\nArrêt demandé.")
    finally: server.server_close()
