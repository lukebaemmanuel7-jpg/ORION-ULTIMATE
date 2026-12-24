import ssl
import unittest
from unittest.mock import Mock, patch
from urllib.error import URLError

from orion_sync_transport import (
    OrionSyncHttpsClient, OrionSyncHttpsServer,
)


def server_context():
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    return context


def client_context():
    return ssl.create_default_context(ssl.Purpose.SERVER_AUTH)


class SyncTransportPolicyTests(unittest.TestCase):
    def test_server_requires_mutual_tls(self):
        context = server_context()
        with self.assertRaises(ValueError):
            OrionSyncHttpsServer("127.0.0.1", 0, ssl_context=context,
                                 receive_handler=lambda _raw: b"ok")

    def test_lan_binding_requires_explicit_opt_in(self):
        context = server_context()
        context.verify_mode = ssl.CERT_REQUIRED
        with self.assertRaises(PermissionError):
            OrionSyncHttpsServer("0.0.0.0", 8443, ssl_context=context,
                                 receive_handler=lambda _raw: b"ok")

    def test_receiver_callback_is_mandatory(self):
        context = server_context()
        context.verify_mode = ssl.CERT_REQUIRED
        with self.assertRaises(TypeError):
            OrionSyncHttpsServer("127.0.0.1", 0, ssl_context=context,
                                 receive_handler=None)

    def test_client_rejects_http_and_unverified_tls(self):
        with self.assertRaises(ValueError):
            OrionSyncHttpsClient.post_wire(
                "http://127.0.0.1:8443/v1/sync", b"wire",
                ssl_context=client_context(),
            )

    def test_client_rejects_bad_paths_and_credentials(self):
        context = ssl.create_default_context(ssl.Purpose.SERVER_AUTH)
        for url in ("https://user:pass@example.invalid/v1/sync",
                    "https://example.invalid/other",
                    "https://example.invalid/v1/sync?debug=1"):
            with self.subTest(url=url), self.assertRaises(ValueError):
                OrionSyncHttpsClient.post_wire(url, b"wire", ssl_context=context)

    def test_client_builds_https_handler_before_network_attempt(self):
        context = ssl.create_default_context(ssl.Purpose.SERVER_AUTH)
        context.minimum_version = ssl.TLSVersion.TLSv1_2
        opener = Mock()
        opener.open.side_effect = URLError("offline")
        with patch("orion_sync_transport.build_opener", return_value=opener):
            with self.assertRaisesRegex(RuntimeError, "Connexion HTTPS ORION impossible"):
                OrionSyncHttpsClient.post_wire(
                    "https://example.invalid/v1/sync", b"wire",
                    ssl_context=context,
                )
        opener.open.assert_called_once()

    def test_client_rejects_empty_or_oversized_wire(self):
        context = ssl.create_default_context(ssl.Purpose.SERVER_AUTH)
        with self.assertRaises(ValueError):
            OrionSyncHttpsClient.post_wire(
                "https://example.invalid/v1/sync", b"",
                ssl_context=context,
            )


if __name__ == "__main__":
    unittest.main()
