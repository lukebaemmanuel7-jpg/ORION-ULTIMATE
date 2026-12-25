import http.client
import ipaddress
from datetime import datetime, timedelta, timezone
import os
import ssl
import tempfile
import unittest
from pathlib import Path

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID

from orion_federation_revocation_https_handler import RevocationHttpResponse
from orion_federation_revocation_transport import (
    ACK_CONTENT_TYPE,
    REQUEST_CONTENT_TYPE,
    REVOCATION_PATH,
    OrionFederationRevocationHttpsServer,
)


def _certificate(directory: Path):
    key = ec.generate_private_key(ec.SECP256R1())
    subject = issuer = x509.Name([
        x509.NameAttribute(NameOID.COMMON_NAME, "127.0.0.1"),
    ])
    now = datetime.now(timezone.utc)
    cert = (
        x509.CertificateBuilder()
        .subject_name(subject)
        .issuer_name(issuer)
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - timedelta(minutes=1))
        .not_valid_after(now + timedelta(days=1))
        .add_extension(x509.SubjectAlternativeName([
            x509.IPAddress(ipaddress.ip_address("127.0.0.1")),
        ]), critical=False)
        .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=True)
        .sign(key, hashes.SHA256())
    )
    cert_path = directory / "server-cert.pem"
    key_path = directory / "server-key.pem"
    cert_path.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    key_path.write_bytes(key.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    ))
    os.chmod(cert_path, 0o600)
    os.chmod(key_path, 0o600)
    return cert_path, key_path


class FederationRevocationHttpsTransportTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.directory = Path(self.temp.name)
        cert_path, key_path = _certificate(self.directory)
        server_context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        server_context.minimum_version = ssl.TLSVersion.TLSv1_2
        server_context.load_cert_chain(str(cert_path), str(key_path))
        self.client_context = ssl.create_default_context(cafile=str(cert_path))
        self.client_context.minimum_version = ssl.TLSVersion.TLSv1_2
        self.calls = []
        self.server = OrionFederationRevocationHttpsServer(
            "127.0.0.1", 0,
            ssl_context=server_context,
            handler=lambda raw: self.calls.append(raw) or RevocationHttpResponse(
                200, ACK_CONTENT_TYPE, b'{"ack":true}'
            ),
            authenticate_token=lambda token: token == "A" * 43,
        )
        self.host, self.port = self.server.start()

    def tearDown(self):
        self.server.close()
        self.temp.cleanup()

    def _post(self, *, token="A" * 43, path=REVOCATION_PATH,
              content_type=REQUEST_CONTENT_TYPE, body=b'{"signed":true}'):
        connection = http.client.HTTPSConnection(
            self.host, self.port, context=self.client_context, timeout=3
        )
        try:
            connection.request(
                "POST", path, body=body,
                headers={
                    "Authorization": "Bearer " + token,
                    "Content-Type": content_type,
                    "Content-Length": str(len(body)),
                },
            )
            response = connection.getresponse()
            return response.status, response.getheader("Content-Type"), response.read()
        finally:
            connection.close()

    def test_authenticated_request_reaches_handler_over_verified_tls(self):
        status, content_type, body = self._post()
        self.assertEqual(status, 200)
        self.assertEqual(content_type, ACK_CONTENT_TYPE)
        self.assertEqual(body, b'{"ack":true}')
        self.assertEqual(self.calls, [b'{"signed":true}'])

    def test_invalid_bridge_token_is_rejected_before_handler(self):
        status, _, _ = self._post(token="B" * 43)
        self.assertEqual(status, 401)
        self.assertEqual(self.calls, [])

    def test_unknown_path_is_rejected(self):
        status, _, _ = self._post(path=REVOCATION_PATH + "?x=1")
        self.assertEqual(status, 404)
        self.assertEqual(self.calls, [])

    def test_wrong_content_type_is_rejected(self):
        status, _, _ = self._post(content_type="application/json")
        self.assertEqual(status, 415)
        self.assertEqual(self.calls, [])

    def test_oversized_content_length_is_rejected_before_handler(self):
        connection = http.client.HTTPSConnection(
            self.host, self.port, context=self.client_context, timeout=3
        )
        try:
            connection.putrequest("POST", REVOCATION_PATH)
            connection.putheader("Authorization", "Bearer " + "A" * 43)
            connection.putheader("Content-Type", REQUEST_CONTENT_TYPE)
            connection.putheader("Content-Length", str(16 * 1024 + 1))
            connection.endheaders()
            response = connection.getresponse()
            self.assertEqual(response.status, 413)
            response.read()
        finally:
            connection.close()
        self.assertEqual(self.calls, [])

    def test_non_loopback_listener_is_rejected(self):
        with self.assertRaises(PermissionError):
            OrionFederationRevocationHttpsServer(
                "0.0.0.0", 0,
                ssl_context=self.server._ssl_context,
                handler=lambda _: RevocationHttpResponse(503, "application/octet-stream", b""),
                authenticate_token=lambda _: False,
            )

    def test_server_requires_tls_server_context(self):
        with self.assertRaises(ValueError):
            OrionFederationRevocationHttpsServer(
                "127.0.0.1", 0,
                ssl_context=ssl.create_default_context(),
                handler=lambda _: RevocationHttpResponse(503, "application/octet-stream", b""),
                authenticate_token=lambda _: False,
            )

    def test_listener_is_explicit_and_close_is_idempotent(self):
        self.assertEqual(self.server.address, ("127.0.0.1", self.port))
        self.server.close()
        self.server.close()
        self.assertIsNone(self.server.address)


    def test_duplicate_authorization_headers_are_rejected_before_handler(self):
        connection = http.client.HTTPSConnection(
            self.host, self.port, context=self.client_context, timeout=3
        )
        try:
            connection.putrequest("POST", REVOCATION_PATH)
            connection.putheader("Authorization", "Bearer " + "A" * 43)
            connection.putheader("Authorization", "Bearer " + "B" * 43)
            connection.putheader("Content-Type", REQUEST_CONTENT_TYPE)
            connection.putheader("Content-Length", "2")
            connection.endheaders()
            response = connection.getresponse()
            self.assertEqual(response.status, 401)
            response.read()
        finally:
            connection.close()
        self.assertEqual(self.calls, [])


    def test_endpoint_is_published_only_after_successful_loopback_bind(self):
        server = OrionFederationRevocationHttpsServer(
            "127.0.0.1", 0,
            ssl_context=self.server._ssl_context,
            handler=lambda _: RevocationHttpResponse(503, "application/octet-stream", b""),
            authenticate_token=lambda _: False,
        )
        self.assertIsNone(server.address)
        self.assertIsNone(server.endpoint)
        host, port = server.start()
        self.assertEqual(("127.0.0.1", port), server.address)
        self.assertEqual(f"https://127.0.0.1:{port}{REVOCATION_PATH}", server.endpoint)
        self.assertNotIn("Bearer", server.endpoint)
        server.close()
        self.assertIsNone(server.endpoint)

    def test_port_conflict_fails_without_publishing_or_leaking_listener(self):
        import socket

        occupied = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        occupied.bind(("127.0.0.1", 0))
        occupied.listen(1)
        port = occupied.getsockname()[1]
        server = OrionFederationRevocationHttpsServer(
            "127.0.0.1", port,
            ssl_context=self.server._ssl_context,
            handler=lambda _: RevocationHttpResponse(503, "application/octet-stream", b""),
            authenticate_token=lambda _: False,
        )
        try:
            with self.assertRaises(OSError):
                server.start()
            self.assertIsNone(server.address)
            self.assertIsNone(server.endpoint)
        finally:
            server.close()
            occupied.close()

    def test_start_is_explicit_and_second_start_is_rejected(self):
        server = OrionFederationRevocationHttpsServer(
            "127.0.0.1", 0,
            ssl_context=self.server._ssl_context,
            handler=lambda _: RevocationHttpResponse(503, "application/octet-stream", b""),
            authenticate_token=lambda _: False,
        )
        try:
            self.assertIsNone(server.address)
            self.assertIsNone(server.endpoint)
            server.start()
            with self.assertRaises(RuntimeError):
                server.start()
        finally:
            server.close()


if __name__ == "__main__":
    unittest.main()
