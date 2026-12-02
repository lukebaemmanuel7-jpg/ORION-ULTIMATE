import unittest
from unittest.mock import Mock
from orion_sync_https_transport import post_sync_envelope

class SyncHttpsTransportTests(unittest.TestCase):
    def test_rejects_plain_http_and_untrusted_url_shapes_before_network(self):
        for url in (
            "http://example.org/v1/sync/inbox",
            "https://user:pass@example.org/v1/sync/inbox",
            "https://example.org/other",
            "https://example.org/v1/sync/inbox?redirect=1",
        ):
            with self.subTest(url=url), self.assertRaises(ValueError):
                post_sync_envelope(url, b"signed", timeout=2)

    def test_rejects_empty_or_oversized_payload(self):
        with self.assertRaises(ValueError):
            post_sync_envelope("https://example.org/v1/sync/inbox", b"")
        with self.assertRaises(ValueError):
            post_sync_envelope("https://example.org/v1/sync/inbox", b"x" * (2 * 1024 * 1024 + 1))

if __name__ == "__main__":
    unittest.main()
