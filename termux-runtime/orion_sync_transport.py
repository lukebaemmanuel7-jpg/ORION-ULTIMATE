"""Opt-in mutual-TLS transport for ORION sync wire messages.

The transport only carries bounded signed envelopes and opaque responses. It
never pairs peers, verifies ORION signatures, acknowledges batches, or imports
memory by itself: the injected receiver must verify the signed protocol and
place accepted data in an approval queue. TLS client certificates add a
transport-level gate; ORION's pinned P-256 ECDSA identity remains authoritative.
"""
from __future__ import annotations

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import ipaddress
import ssl
import threading
from typing import Callable
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, HTTPSHandler, Request, build_opener
from urllib.parse import urlsplit

from orion_sync_protocol import MAX_WIRE_BYTES


MAX_RESPONSE_BYTES = 16 * 1024 + 256
SYNC_PATH = "/v1/sync"


def _is_loopback(host: str) -> bool:
    try:
        return ipaddress.ip_address(host).is_loopback
    except ValueError:
        return host.lower() == "localhost"


def _validate_server_context(context: ssl.SSLContext) -> None:
    if not isinstance(context, ssl.SSLContext) or context.protocol != ssl.PROTOCOL_TLS_SERVER:
        raise ValueError("Un contexte TLS serveur est obligatoire.")
    if context.verify_mode != ssl.CERT_REQUIRED:
        raise ValueError("Le serveur doit exiger un certificat client (mTLS).")
    if context.minimum_version < ssl.TLSVersion.TLSv1_2:
        raise ValueError("TLS 1.2 minimum est obligatoire.")


def _validate_client_context(context: ssl.SSLContext) -> None:
    if not isinstance(context, ssl.SSLContext) or context.protocol != ssl.PROTOCOL_TLS_CLIENT:
        raise ValueError("Un contexte TLS client est obligatoire.")
    if context.verify_mode != ssl.CERT_REQUIRED or not context.check_hostname:
        raise ValueError("La validation du certificat et du nom du serveur est obligatoire.")
    if context.minimum_version < ssl.TLSVersion.TLSv1_2:
        raise ValueError("TLS 1.2 minimum est obligatoire.")


class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class OrionSyncHttpsClient:
    """Sends one signed wire envelope using verified HTTPS/mutual TLS."""

    @staticmethod
    def post_wire(url: str, wire_message: bytes, *,
                  ssl_context: ssl.SSLContext, timeout: float = 10.0) -> bytes:
        _validate_client_context(ssl_context)
        parsed = urlsplit(url)
        if (parsed.scheme != "https" or not parsed.hostname or parsed.username
            or parsed.password or parsed.query or parsed.fragment
            or parsed.path not in ("", SYNC_PATH)):
            raise ValueError("URL HTTPS ORION invalide.")
        if not isinstance(wire_message, bytes) or not 1 <= len(wire_message) <= MAX_WIRE_BYTES:
            raise ValueError("Message ORION vide ou supérieur à la limite autorisée.")
        if not 1 <= timeout <= 30:
            raise ValueError("Délai réseau hors limites.")
        target = url if parsed.path == SYNC_PATH else url.rstrip("/") + SYNC_PATH
        content_type = (
            "application/orion-sync-aead"
            if wire_message.startswith(b"ORION-SYNC-AEAD")
            else "application/orion-sync+json"
        )
        request = Request(
            target, data=wire_message,
            headers={"Content-Type": content_type,
                     "Accept": "application/octet-stream",
                     "Content-Length": str(len(wire_message))},
            method="POST",
        )
        opener = build_opener(_NoRedirect(), HTTPSHandler(context=ssl_context))
        try:
            with opener.open(request, timeout=timeout) as response:
                if response.status != 200:
                    raise RuntimeError("Le pair ORION a retourné un statut inattendu.")
                body = response.read(MAX_RESPONSE_BYTES + 1)
        except HTTPError as exc:
            status_code = exc.code
            exc.close()
            raise RuntimeError(
                f"Échec HTTP du pair ORION : {status_code}."
            ) from exc
        except (URLError, TimeoutError, OSError) as exc:
            raise RuntimeError("Connexion HTTPS ORION impossible.") from exc
        if len(body) > MAX_RESPONSE_BYTES:
            raise RuntimeError("Réponse HTTPS ORION trop volumineuse.")
        return body


class OrionSyncHttpsServer:
    """Explicitly started HTTPS endpoint with mutual TLS and strict framing."""

    def __init__(self, host: str, port: int, *, ssl_context: ssl.SSLContext,
                 receive_handler: Callable[[bytes], bytes],
                 allow_lan: bool = False):
        _validate_server_context(ssl_context)
        if not isinstance(host, str) or not host or not 0 <= port <= 65535:
            raise ValueError("Adresse d'écoute ORION invalide.")
        if not _is_loopback(host) and allow_lan is not True:
            raise PermissionError("L'écoute LAN exige allow_lan=True explicite.")
        if not callable(receive_handler):
            raise TypeError("Un gestionnaire de réception explicite est obligatoire.")
        self.host, self.port = host, port
        self._ssl_context = ssl_context
        self._receive_handler = receive_handler
        self._httpd = None
        self._thread = None

    def start(self) -> tuple[str, int]:
        if self._httpd is not None:
            raise RuntimeError("Le serveur ORION est déjà démarré.")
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
            server_version = "ORION-Sync"
            sys_version = ""

            def setup(self):
                super().setup()
                self.connection.settimeout(10)

            def log_message(self, _format, *args):
                # Never log request bodies, query data, or peer-provided strings.
                return

            def _reply(self, status: int, body: bytes = b"") -> None:
                self.send_response(status)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Content-Length", str(len(body)))
                self.send_header("Connection", "close")
                self.end_headers()
                if body:
                    self.wfile.write(body)
                self.close_connection = True

            def do_GET(self):
                self._reply(405)

            def do_POST(self):
                if self.path != SYNC_PATH:
                    self._reply(404)
                    return
                if self.headers.get("Transfer-Encoding") is not None:
                    self._reply(400)
                    return
                if self.headers.get_content_type() not in {
                    "application/orion-sync+json", "application/orion-sync-aead"
                }:
                    self._reply(415)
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
                if not 1 <= length <= MAX_WIRE_BYTES:
                    self._reply(413)
                    return
                try:
                    message = self.rfile.read(length)
                    if len(message) != length:
                        self._reply(400)
                        return
                    response = owner._receive_handler(message)
                    if not isinstance(response, bytes) or len(response) > MAX_RESPONSE_BYTES:
                        self._reply(500)
                        return
                    self._reply(200, response)
                except PermissionError:
                    self._reply(403)
                except (ValueError, TypeError):
                    self._reply(400)
                except Exception:
                    self._reply(500)

        self._httpd = BoundedThreadingHTTPServer((self.host, self.port), Handler)
        self._httpd.daemon_threads = True
        self._httpd.socket = self._wrap_socket(self._httpd.socket, self._ssl_context)
        self._thread = threading.Thread(target=self._httpd.serve_forever,
                                         name="orion-sync-https", daemon=True)
        self._thread.start()
        return self._httpd.server_address[0], self._httpd.server_address[1]

    @property
    def _ssl_context(self):
        return self.__ssl_context

    @_ssl_context.setter
    def _ssl_context(self, value):
        self.__ssl_context = value

    def _wrap_socket(self, sock, context):
        return context.wrap_socket(sock, server_side=True)

    def close(self) -> None:
        if self._httpd is not None:
            self._httpd.shutdown()
            self._httpd.server_close()
            self._httpd = None
        if self._thread is not None:
            self._thread.join(timeout=2)
            self._thread = None

    def __enter__(self):
        return self

    def __exit__(self, *_exc):
        self.close()
