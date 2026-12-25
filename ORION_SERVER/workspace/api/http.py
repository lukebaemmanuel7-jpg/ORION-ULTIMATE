"""Loopback-first, bounded HTTP API; no shell or arbitrary path endpoints."""
from __future__ import annotations
import base64
import binascii
import json
from pathlib import Path
import signal
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import BoundedSemaphore
from urllib.parse import parse_qs, urlsplit
from api.auth import valid_bearer
from core.coordinator import QueueFull

MAX_BODY = 16 * 1024
MAX_DOCUMENT_BYTES = 12 * 1024 * 1024
MAX_DOCUMENT_BODY = 17 * 1024 * 1024
MAX_REQUEST_WORKERS = 4
API_PROTOCOL = "orion.server.v1"
SUPPORTED_CLIENTS = ("android-apk", "web", "termux-local")
WEB_ROOT = Path(__file__).resolve().parents[1] / "web"
WEB_ASSETS = {
    "/": ("index.html", "text/html; charset=utf-8"),
    "/index.html": ("index.html", "text/html; charset=utf-8"),
    "/style.css": ("style.css", "text/css; charset=utf-8"),
    "/app.js": ("app.js", "text/javascript; charset=utf-8"),
}


class BoundedThreadingHTTPServer(ThreadingHTTPServer):
    """Caps unauthenticated connection fan-out before request handlers are spawned."""

    daemon_threads = False
    block_on_close = True

    def __init__(self, server_address, RequestHandlerClass, *, max_workers=MAX_REQUEST_WORKERS):
        if not 1 <= max_workers <= 32:
            raise ValueError("Limite de workers HTTP invalide.")
        self._request_slots = BoundedSemaphore(max_workers)
        super().__init__(server_address, RequestHandlerClass)

    def process_request(self, request, client_address):
        if not self._request_slots.acquire(blocking=False):
            try:
                request.sendall(
                    b"HTTP/1.1 503 Service Unavailable\r\n"
                    b"Connection: close\r\nContent-Length: 0\r\n\r\n"
                )
            except OSError:
                pass
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except BaseException:
            self._request_slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self._request_slots.release()


def make_handler(core, token, bridge_authenticator=None):
    class Handler(BaseHTTPRequestHandler):
        server_version = "ORION-Server/0.3.0"
        sys_version = ""

        def setup(self):
            self.request.settimeout(15)
            super().setup()

        def handle_expect_100(self):
            # Do not invite an unauthenticated client to upload a large body before
            # the normal request handler has checked its bearer credential.
            self.send_response(417, "Expectation Failed")
            self.send_header("Connection", "close")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return False

        def log_message(self, fmt, *args):
            return

        def _send(self, status, payload):
            raw = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            if status == 405:
                self.send_header("Allow", "GET, POST")
            self.end_headers()
            self.wfile.write(raw)

        def _send_static(self, path):
            asset = WEB_ASSETS.get(path)
            if asset is None:
                return False
            filename, content_type = asset
            try:
                body = (WEB_ROOT / filename).read_bytes()
            except OSError:
                self._send(503, {"error": "WEB_ASSET_UNAVAILABLE"})
                return True
            self.send_response(200)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("X-Frame-Options", "DENY")
            self.send_header("Referrer-Policy", "no-referrer")
            self.send_header(
                "Content-Security-Policy",
                "default-src 'self'; script-src 'self'; style-src 'self'; "
                "connect-src 'self'; img-src 'self' data:; object-src 'none'; "
                "base-uri 'none'; frame-ancestors 'none'",
            )
            self.end_headers()
            self.wfile.write(body)
            return True

        def _authorized(self):
            authorization = self.headers.get("Authorization", "")
            supplied = authorization[7:].strip() if authorization.startswith("Bearer ") else None
            if valid_bearer(authorization, token):
                return True
            if bridge_authenticator is not None and bridge_authenticator.authenticate_token(supplied):
                return True
            self._send(401, {"error": "UNAUTHORIZED"})
            return False

        def do_GET(self):
            path = urlsplit(self.path).path
            if path == "/health":
                return self._send(200, {"status": "ok", "service": "ORION SERVER"})
            if self._send_static(path):
                return
            if path in {"/v1/auth/challenge", "/api/auth/challenge"}:
                if bridge_authenticator is None:
                    return self._send(503, {"error": "BRIDGE_AUTH_UNAVAILABLE"})
                query = urlsplit(self.path).query
                if len(query) > 256:
                    return self._send(400, {"error": "INVALID_CHALLENGE"})
                try:
                    parameters = parse_qs(
                        query, keep_blank_values=True, strict_parsing=True, max_num_fields=1
                    )
                    nonces = parameters.get("nonce", [])
                    if set(parameters) != {"nonce"} or len(nonces) != 1:
                        raise ValueError("invalid nonce parameters")
                    return self._send(200, bridge_authenticator.challenge(nonces[0]))
                except ValueError:
                    return self._send(400, {"error": "INVALID_CHALLENGE"})
            if not self._authorized():
                return
            if path == "/v1/handshake":
                client = self.headers.get("X-ORION-Client", "").strip().lower()
                if client and client not in SUPPORTED_CLIENTS:
                    return self._send(400, {"error": "UNSUPPORTED_CLIENT"})
                return self._send(200, {
                    "protocol": API_PROTOCOL,
                    "server": "ORION SERVER",
                    "version": "0.3.0",
                    "client": client or None,
                    "supported_clients": list(SUPPORTED_CLIENTS),
                    "endpoints": {
                        "health": "GET /health",
                        "handshake": "GET /v1/handshake",
                        "bridge_challenge": "GET /v1/auth/challenge?nonce=<client_nonce>",
                        "status": "GET /v1/status",
                        "resources": "GET /v1/resources",
                        "capabilities": "GET /v1/capabilities",
                        "tasks": "POST /v1/tasks",
                        "document_parse": "POST /v1/documents/parse (base64, max 12 MiB)",
                    },
                    "authentication": "bearer",
                })
            if path == "/v1/status":
                return self._send(200, core.status())
            if path == "/v1/resources":
                return self._send(200, {"resources": core.resource_snapshot()})
            if path == "/v1/capabilities":
                return self._send(200, {
                    "protocol": API_PROTOCOL,
                    "execution_profile": core.resource_snapshot().get("execution_profile", "unknown"),
                    "capabilities": core.capabilities.describe(core.model.available),
                })
            self._send(404, {"error": "NOT_FOUND"})

        def do_PUT(self):
            return self._send(405, {"error": "METHOD_NOT_ALLOWED"})

        def do_PATCH(self):
            return self._send(405, {"error": "METHOD_NOT_ALLOWED"})

        def do_DELETE(self):
            return self._send(405, {"error": "METHOD_NOT_ALLOWED"})

        def do_OPTIONS(self):
            return self._send(405, {"error": "METHOD_NOT_ALLOWED"})

        def do_POST(self):
            request_path = urlsplit(self.path).path
            if request_path not in {"/v1/tasks", "/v1/documents/parse"}:
                return self._send(404, {"error": "NOT_FOUND"})
            if self.headers.get("Expect"):
                return self._send(417, {"error": "EXPECTATION_NOT_SUPPORTED"})
            if not self._authorized():
                return
            if self.headers.get_all("Transfer-Encoding"):
                return self._send(400, {"error": "INVALID_TRANSFER_ENCODING"})
            lengths = self.headers.get_all("Content-Length", [])
            if not lengths:
                return self._send(411, {"error": "CONTENT_LENGTH_REQUIRED"})
            if len(lengths) != 1:
                return self._send(400, {"error": "INVALID_CONTENT_LENGTH"})
            length_text = lengths[0].strip()
            if (not length_text.isascii() or not length_text.isdigit()
                or len(length_text) > 10):
                return self._send(400, {"error": "INVALID_CONTENT_LENGTH"})
            length = int(length_text)
            body_limit = MAX_BODY if request_path == "/v1/tasks" else MAX_DOCUMENT_BODY
            if length > body_limit:
                return self._send(413, {"error": "REQUEST_TOO_LARGE"})
            if length < 1:
                return self._send(400, {"error": "INVALID_REQUEST"})
            if self.headers.get_content_type() != "application/json":
                return self._send(415, {"error": "JSON_REQUIRED"})
            try:
                raw_body = self.rfile.read(length)
                if len(raw_body) != length:
                    return self._send(400, {"error": "INVALID_REQUEST"})
                payload = json.loads(raw_body.decode("utf-8"))
                if not isinstance(payload, dict):
                    raise ValueError
                if request_path == "/v1/tasks":
                    if "input" not in payload or set(payload) - {"input", "context"}:
                        raise ValueError
                    if "context" in payload and not isinstance(payload["context"], dict):
                        return self._send(400, {"error": "INVALID_CONTEXT"})
                    result = core.execute(payload["input"], context=payload.get("context"))
                    return self._send(200, result)

                if (not {"file_name", "data_base64"}.issubset(payload)
                    or set(payload) - {"file_name", "data_base64", "mime_type"}):
                    raise ValueError
                file_name = payload["file_name"]
                encoded = payload["data_base64"]
                mime_type = payload.get("mime_type")
                encoded_limit = ((MAX_DOCUMENT_BYTES + 2) // 3) * 4
                if (not isinstance(file_name, str) or not file_name.strip() or len(file_name) > 120
                    or not isinstance(encoded, str) or len(encoded) > encoded_limit
                    or (mime_type is not None and (not isinstance(mime_type, str) or len(mime_type) > 120))):
                    raise ValueError
                try:
                    document_bytes = base64.b64decode(encoded, validate=True)
                except (binascii.Error, ValueError):
                    raise ValueError from None
                if not document_bytes or len(document_bytes) > MAX_DOCUMENT_BYTES:
                    raise ValueError
                return self._send(200, core.parse_document(file_name, document_bytes, mime_type))
            except QueueFull:
                return self._send(429, {"error": "CORE_QUEUE_FULL"})
            except TimeoutError:
                return self._send(503, {"error": "CORE_QUEUE_TIMEOUT"})
            except (UnicodeDecodeError, json.JSONDecodeError, ValueError):
                return self._send(400, {"error": "INVALID_REQUEST"})
            except Exception:
                return self._send(500, {"error": "INTERNAL_ERROR"})

    return Handler


def serve(config, core, token):
    server = BoundedThreadingHTTPServer(
        (config.host, config.port),
        make_handler(core, token, getattr(core, "bridge_authenticator", None)),
    )
    # Wait for in-flight request threads before closing a managed model process.
    server.daemon_threads = False
    server.block_on_close = True
    print(f"ORION SERVER prêt sur http://{config.host}:{server.server_address[1]}", flush=True)
    previous_handlers = {}

    def request_shutdown(_signum, _frame):
        raise KeyboardInterrupt

    for signum in (signal.SIGINT, signal.SIGTERM):
        try:
            previous_handlers[signum] = signal.signal(signum, request_shutdown)
        except ValueError:
            # Embedded/test callers may run the server outside the main thread.
            pass
    try:
        server.serve_forever(poll_interval=0.5)
    finally:
        for signum, previous in previous_handlers.items():
            signal.signal(signum, previous)
        server.server_close()
        close = getattr(core, "close", None)
        if callable(close):
            close()
