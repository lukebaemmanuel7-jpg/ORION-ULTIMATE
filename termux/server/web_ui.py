#!/usr/bin/env python3
"""ORION mobile web UI with same-origin, loopback-only API proxy."""
from __future__ import annotations
import os
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from urllib.parse import urlsplit

WEB_ROOT = Path(__file__).resolve().parent / "web"
API_BASE = os.environ.get("ORION_API_PROXY", "http://127.0.0.1:8002").rstrip("/")
HOST = "127.0.0.1"
PORT = int(os.environ.get("ORION_UI_PORT", "8788"))
MAX_BODY = 28 * 1024 * 1024
MAX_JSON_BODY = 64 * 1024
GET_ROUTES = {"/api/health"}
POST_ROUTES = {
    "/api/auth/login", "/api/auth/logout", "/api/chat", "/api/chat/history", "/api/chat/clear",
    "/api/memory/save", "/api/memory/search", "/api/memory/list", "/api/memory/export", "/api/memory/import", "/api/memory/delete",
    "/api/knowledge/save", "/api/knowledge/search", "/api/knowledge/list", "/api/knowledge/export", "/api/knowledge/import", "/api/knowledge/delete",
    "/api/documents/import", "/api/documents/upload", "/api/documents/search", "/api/documents/list", "/api/documents/delete",
    "/api/web/search", "/api/translate",
    "/api/tasks/plan", "/api/tasks/list", "/api/tasks/confirm",
}

class Handler(SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=str(WEB_ROOT), **kwargs)

    def log_message(self, fmt, *args):
        # Do not log request bodies, credentials, or Authorization headers.
        print("[ORION-UI] " + (fmt % args), flush=True)

    def end_headers(self):
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Security-Policy",
                         "default-src 'self'; connect-src 'self'; style-src 'self'; script-src 'self'; img-src 'self' data:; base-uri 'none'; frame-ancestors 'none'")
        super().end_headers()

    def _proxy(self, method: str):
        route = self.path.split("?", 1)[0]
        allowed = GET_ROUTES if method == "GET" else POST_ROUTES
        if route not in allowed:
            self.send_error(404)
            return
        body = b""
        if method == "POST":
            try:
                length = int(self.headers.get("Content-Length", "0"))
            except ValueError:
                self.send_error(400); return
            limit = MAX_BODY if self.path.split("?", 1)[0] == "/api/documents/upload" else MAX_JSON_BODY
            if length < 2 or length > limit:
                self.send_error(413); return
            body = self.rfile.read(length)
        headers = {"Accept": "application/json"}
        if method == "POST":
            headers["Content-Type"] = self.headers.get("Content-Type", "application/json")
        auth = self.headers.get("Authorization")
        if auth and len(auth) <= 4096:
            headers["Authorization"] = auth
        req = Request(API_BASE + route[4:], data=body if method == "POST" else None,
                      headers=headers, method=method)
        try:
            with urlopen(req, timeout=95) as response:
                payload = response.read(2 * 1024 * 1024)
                status = response.status
        except HTTPError as exc:
            payload, status = exc.read(2 * 1024 * 1024), exc.code
        except (URLError, TimeoutError, OSError):
            payload, status = b'{"error":"API ORION indisponible."}', 502
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def do_GET(self):
        if self.path.startswith("/api/"):
            self._proxy("GET")
        else:
            super().do_GET()

    def do_POST(self):
        if self.path.startswith("/api/"):
            self._proxy("POST")
        else:
            self.send_error(404)

    def list_directory(self, path):
        self.send_error(403, "Directory listing disabled")
        return None

def main():
    if not 1 <= PORT <= 65535:
        raise SystemExit("ORION_UI_PORT invalide.")
    upstream = urlsplit(API_BASE)
    if upstream.scheme != "http" or upstream.hostname not in {"127.0.0.1", "localhost", "::1"}:
        raise SystemExit("Refus d'un proxy API non local : ORION_API_PROXY doit cibler loopback en HTTP.")
    if upstream.path not in {"", "/"} or upstream.query or upstream.fragment:
        raise SystemExit("ORION_API_PROXY doit être une URL de base locale sans chemin ni paramètres.")
    server = ThreadingHTTPServer((HOST, PORT), Handler)
    server.daemon_threads = True
    print(f"ORION UI prête sur http://{HOST}:{PORT}", flush=True)
    try:
        server.serve_forever(poll_interval=0.5)
    finally:
        server.server_close()

if __name__ == "__main__":
    main()
