"""Loopback-only TLS transport for signed federation revocation events.

TLS material and bridge authentication are supplied by the host. This module
never creates certificates, pairing tokens, trust roots, or federation keys.
The listener is explicitly started by its caller and is never auto-started.
"""
from __future__ import annotations

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import ipaddress
import ssl
import threading
from typing import Callable

from orion_federation_revocation_https_handler import (
    MAX_REVOCATION_ACK_BYTES,
    MAX_REVOCATION_REQUEST_BYTES,
    RevocationHttpResponse,
)

REVOCATION_PATH = "/api/federation/revocations"
REQUEST_CONTENT_TYPE = "application/orion-federation-revocation+json"
ACK_CONTENT_TYPE = "application/orion-revocation-ack+json"


def _validate_server_context(context: ssl.SSLContext) -> None:
    if not isinstance(context, ssl.SSLContext) or context.protocol != ssl.PROTOCOL_TLS_SERVER:
        raise ValueError("Un contexte TLS serveur est obligatoire.")
    if context.minimum_version < ssl.TLSVersion.TLSv1_2:
        raise ValueError("TLS 1.2 minimum est obligatoire.")
    if context.verify_mode != ssl.CERT_NONE:
        raise ValueError("Ce canal local utilise le jeton bridge; le mode TLS client doit être CERT_NONE.")


def _is_loopback(host: str) -> bool:
    if not isinstance(host, str) or not host:
        return False
    if host.lower() == "localhost":
        return True
    try:
        return ipaddress.ip_address(host).is_loopback
    except ValueError:
        return False


class OrionFederationRevocationHttpsServer:
    """Bounded HTTPS listener; callers must explicitly call start()."""

    def __init__(
        self,
        host: str,
        port: int,
        *,
        ssl_context: ssl.SSLContext,
        handler: Callable[[bytes], RevocationHttpResponse],
        authenticate_token: Callable[[str], bool],
    ):
        _validate_server_context(ssl_context)
        if not _is_loopback(host):
            raise PermissionError("Le serveur de révocation est limité à localhost.")
        if type(port) is not int or not 0 <= port <= 65535:
            raise ValueError("Port HTTPS invalide.")
        if not callable(handler) or not callable(authenticate_token):
            raise TypeError("Handler et authentificateur bridge obligatoires.")
        self.host = host
        self.port = port
        self._ssl_context = ssl_context
        self._handler = handler
        self._authenticate_token = authenticate_token
        self._httpd = None
        self._thread = None
        self._lock = threading.RLock()

    @property
    def address(self) -> tuple[str, int] | None:
        with self._lock:
            if self._httpd is None:
                return None
            host, port = self._httpd.server_address[:2]
            return str(host), int(port)

    @property
    def endpoint(self) -> str | None:
        """Return the public-to-the-local-host URL only while the socket is bound."""
        address = self.address
        if address is None:
            return None
        host, port = address
        try:
            parsed_address = ipaddress.ip_address(host)
        except ValueError:
            return None
        if not parsed_address.is_loopback or parsed_address.version != 4:
            return None
        return f"https://{parsed_address.compressed}:{port}{REVOCATION_PATH}"

    def start(self) -> tuple[str, int]:
        with self._lock:
            if self._httpd is not None:
                raise RuntimeError("Le serveur de révocation est déjà démarré.")
            owner = self

            class BoundedThreadingHTTPServer(ThreadingHTTPServer):
                request_slots = threading.BoundedSemaphore(4)

                def process_request(self, request, client_address):
                    if not self.request_slots.acquire(blocking=False):
                        self.shutdown_request(request)
                        return
                    try:
                        super().process_request(request, client_address)
                    except Exception:
                        self.request_slots.release()
                        raise

                def process_request_thread(self, request, client_address):
                    try:
                        super().process_request_thread(request, client_address)
                    finally:
                        self.request_slots.release()

            class Handler(BaseHTTPRequestHandler):
                protocol_version = "HTTP/1.1"
                server_version = "ORION-Federation-Revocation"
                sys_version = ""

                def setup(self):
                    super().setup()
                    self.connection.settimeout(10)

                def log_message(self, _format, *args):
                    # Never log bearer credentials, request bodies, or peer data.
                    return

                def handle_expect_100(self):
                    self.send_error(417)
                    return False

                def _reply(self, status: int, content_type: str = "application/octet-stream",
                           body: bytes = b"") -> None:
                    self.send_response(status)
                    self.send_header("Content-Type", content_type)
                    self.send_header("Content-Length", str(len(body)))
                    self.send_header("Connection", "close")
                    self.end_headers()
                    if body:
                        self.wfile.write(body)
                    self.close_connection = True

                def do_GET(self):
                    self._reply(405)

                def do_PUT(self):
                    self._reply(405)

                def do_DELETE(self):
                    self._reply(405)

                def do_POST(self):
                    if self.path != REVOCATION_PATH:
                        self._reply(404)
                        return
                    if self.headers.get("Transfer-Encoding") is not None:
                        self._reply(400)
                        return
                    content_types = self.headers.get_all("Content-Type", [])
                    if len(content_types) != 1:
                        self._reply(415)
                        return
                    if self.headers.get_content_type() != REQUEST_CONTENT_TYPE:
                        self._reply(415)
                        return
                    auth_values = self.headers.get_all("Authorization", [])
                    if len(auth_values) != 1:
                        self._reply(401)
                        return
                    auth_value = auth_values[0]
                    if not auth_value.startswith("Bearer ") or len(auth_value) > 128:
                        self._reply(401)
                        return
                    token = auth_value[7:]
                    try:
                        authenticated = owner._authenticate_token(token) is True
                    except Exception:
                        authenticated = False
                    if not authenticated:
                        self._reply(401)
                        return
                    lengths = self.headers.get_all("Content-Length", [])
                    if len(lengths) != 1:
                        self._reply(400)
                        return
                    raw_length = lengths[0]
                    if not raw_length.isascii() or not raw_length.isdecimal():
                        self._reply(411)
                        return
                    length = int(raw_length)
                    if not 1 <= length <= MAX_REVOCATION_REQUEST_BYTES:
                        self._reply(413)
                        return
                    try:
                        raw_body = self.rfile.read(length)
                        if len(raw_body) != length:
                            self._reply(400)
                            return
                        response = owner._handler(raw_body)
                        if not isinstance(response, RevocationHttpResponse):
                            self._reply(503)
                            return
                        if (type(response.status_code) is not int or
                            response.status_code not in {200, 400, 401, 403, 409, 413, 503} or
                            not isinstance(response.body, bytes) or
                            len(response.body) > MAX_REVOCATION_ACK_BYTES or
                            (response.status_code == 200 and not response.body)):
                            self._reply(503)
                            return
                        content_type = (
                            ACK_CONTENT_TYPE if response.status_code == 200
                            else "application/octet-stream"
                        )
                        if response.status_code == 200 and response.content_type != ACK_CONTENT_TYPE:
                            self._reply(503)
                            return
                        self._reply(response.status_code, content_type, response.body)
                    except (ValueError, TypeError):
                        self._reply(400)
                    except Exception:
                        self._reply(503)

            httpd = BoundedThreadingHTTPServer((self.host, self.port), Handler)
            httpd.daemon_threads = True
            try:
                httpd.socket = self._ssl_context.wrap_socket(httpd.socket, server_side=True)
            except Exception:
                httpd.server_close()
                raise
            thread = threading.Thread(
                target=httpd.serve_forever,
                name="orion-federation-revocation-https",
                daemon=True,
            )
            self._httpd = httpd
            self._thread = thread
            try:
                thread.start()
            except Exception:
                self._httpd = None
                self._thread = None
                httpd.server_close()
                raise
            host, port = httpd.server_address[:2]
            return str(host), int(port)

    def close(self) -> None:
        with self._lock:
            httpd, thread = self._httpd, self._thread
            self._httpd = None
            self._thread = None
        if httpd is not None:
            httpd.shutdown()
            httpd.server_close()
        if thread is not None:
            thread.join(timeout=2)

    def __enter__(self):
        self.start()
        return self

    def __exit__(self, *_exc):
        self.close()
