"""TLS-only HTTP transport for the signed ORION sync protocol."""
from __future__ import annotations
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import Request, build_opener, HTTPSHandler, HTTPRedirectHandler
import ssl

MAX_HTTP_BODY = 2 * 1024 * 1024
SYNC_PATH = "/v1/sync/inbox"

class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError("Les redirections HTTPS sont interdites pour la synchronisation.")

def post_sync_envelope(endpoint: str, wire_message: bytes, *, timeout: float = 15.0) -> bytes:
    parsed = urlsplit(endpoint)
    if (parsed.scheme != "https" or not parsed.hostname or parsed.username is not None
        or parsed.password is not None or parsed.query or parsed.fragment
        or parsed.path != SYNC_PATH):
        raise ValueError("Le point de synchronisation doit être HTTPS et utiliser /v1/sync/inbox.")
    if not isinstance(wire_message, bytes) or not 1 <= len(wire_message) <= MAX_HTTP_BODY:
        raise ValueError("Enveloppe de synchronisation vide ou trop volumineuse.")
    if not 1 <= timeout <= 60:
        raise ValueError("Délai réseau hors limites.")
    request = Request(endpoint, data=wire_message, method="POST", headers={
        "Content-Type": "application/vnd.orion.sync+json",
        "Accept": "application/vnd.orion.sync+json",
    })
    opener = build_opener(_NoRedirect(), HTTPSHandler(context=ssl.create_default_context()))
    try:
        with opener.open(request, timeout=timeout) as response:
            if response.status != 200:
                raise OSError(f"Réponse HTTP inattendue : {response.status}")
            body = response.read(MAX_HTTP_BODY + 1)
            if not body or len(body) > MAX_HTTP_BODY:
                raise ValueError("Accusé de réception vide ou trop volumineux.")
            return body
    except HTTPError as exc:
        raise OSError(f"Échec HTTPS ORION : HTTP {exc.code}") from exc
    except URLError as exc:
        raise OSError("Connexion HTTPS ORION impossible.") from exc

class OrionSyncHttpsServer:
    """Small TLS server. Certificate provisioning and firewall policy are external."""
    def __init__(self, host: str, port: int, receiver, *, certificate: str, private_key: str, outbox_provider=None, outbox_getter=None, ack_receiver=None):
        if not callable(receiver) or not 1 <= int(port) <= 65535:
            raise ValueError("Configuration du serveur invalide.")
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.minimum_version = ssl.TLSVersion.TLSv1_2
        context.load_cert_chain(certificate, private_key)
        self.receiver = receiver
        receiver_fn = receiver
        self.outbox_provider = outbox_provider
        self.ack_receiver = ack_receiver

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                if self.path != "/v1/sync/outbox" or not callable(self.server.outbox_provider):
                    self.send_error(404)
                    return
                device_id = self.headers.get("X-ORION-DEVICE-ID", "")
                key_id = self.headers.get("X-ORION-KEY-ID", "")
                recipient_id = self.headers.get("X-ORION-RECIPIENT-ID", "")
                nonce = self.headers.get("X-ORION-NONCE", "")
                signature_text = self.headers.get("X-ORION-SIGNATURE", "")
                if not all((device_id, key_id, recipient_id, nonce, signature_text)):
                    self.send_error(401)
                    return
                if (len(device_id) > 128 or len(key_id) > 128 or len(recipient_id) > 128
                    or len(nonce) > 128 or len(signature_text) > 1024):
                    self.send_error(431)
                    return
                try:
                    import base64
                    signature = base64.b64decode(signature_text, validate=True)
                    if not self.server.outbox_provider(device_id, key_id, recipient_id, nonce, signature):
                        self.send_error(403)
                        return
                    wire = self.server.outbox_getter(device_id)
                    if wire is None:
                        self.send_response(204)
                        self.send_header("Cache-Control", "no-store")
                        self.end_headers()
                        return
                    if not isinstance(wire, bytes) or not 1 <= len(wire) <= MAX_HTTP_BODY:
                        raise ValueError("Enveloppe sortante invalide.")
                except Exception:
                    self.send_error(500)
                    return
                self.send_response(200)
                self.send_header("Content-Type", "application/vnd.orion.sync+json")
                self.send_header("Content-Length", str(len(wire)))
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                self.wfile.write(wire)

            def do_POST(self):
                if self.path not in (SYNC_PATH, "/v1/sync/ack"):
                    self.send_error(404)
                    return
                if self.headers.get("Content-Type", "").split(";")[0].strip().lower() != "application/vnd.orion.sync+json":
                    self.send_error(415)
                    return
                try:
                    length = int(self.headers.get("Content-Length", "-1"))
                except ValueError:
                    self.send_error(400)
                    return
                if not 1 <= length <= MAX_HTTP_BODY:
                    self.send_error(413)
                    return
                raw = self.rfile.read(length)
                if len(raw) != length:
                    self.send_error(400)
                    return
                try:
                    if self.path == "/v1/sync/ack":
                        if not callable(self.server.ack_receiver) or not self.server.ack_receiver(raw):
                            raise PermissionError("Accusé non vérifié.")
                        ack = b'{"status":"acknowledged"}'
                    else:
                        ack = receiver_fn(raw)
                        if not isinstance(ack, bytes) or not 1 <= len(ack) <= MAX_HTTP_BODY:
                            raise ValueError("Accusé invalide.")
                except PermissionError:
                    self.send_error(403)
                    return
                except (ValueError, TypeError):
                    self.send_error(400)
                    return
                except Exception:
                    self.send_error(500)
                    return
                self.send_response(200)
                self.send_header("Content-Type", "application/vnd.orion.sync+json")
                self.send_header("Content-Length", str(len(ack)))
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                self.wfile.write(ack)

            def log_message(self, fmt, *args):
                # Avoid logging request bodies or device identifiers.
                return

        self.httpd = ThreadingHTTPServer((host, int(port)), Handler)
        self.httpd.outbox_provider = outbox_provider
        self.httpd.outbox_getter = outbox_getter if outbox_getter is not None else (lambda _device_id: None)
        self.httpd.ack_receiver = ack_receiver
        self.httpd.daemon_threads = True
        self.httpd.socket = context.wrap_socket(self.httpd.socket, server_side=True)

    def serve_forever(self):
        self.httpd.serve_forever()

    def shutdown(self):
        self.httpd.shutdown()
        self.httpd.server_close()
