"""Tests de garde-fous de démarrage de l'API Termux (sans réseau réel)."""
import unittest
from unittest.mock import patch

import api


class ApiStartupSecurityTests(unittest.TestCase):
    def test_refuses_binding_to_non_loopback_interface(self):
        with patch.object(api, "HOST", "0.0.0.0"):
            with self.assertRaisesRegex(SystemExit, "Refus d'écoute distante"):
                api.main()

    def test_refuses_remote_or_non_http_llm_upstream(self):
        cases = (
            "https://127.0.0.1:8080/v1/chat/completions",
            "http://example.com/v1/chat/completions",
            "http://192.0.2.10:8080/v1/chat/completions",
        )
        for endpoint in cases:
            with self.subTest(endpoint=endpoint), patch.object(api, "UPSTREAM", endpoint):
                with self.assertRaisesRegex(SystemExit, "Refus d'un moteur amont non local"):
                    api.main()

    def test_refuses_invalid_api_port(self):
        with patch.object(api, "HOST", "127.0.0.1"), \
             patch.object(api, "UPSTREAM", "http://127.0.0.1:8080/v1/chat/completions"), \
             patch.object(api, "PORT", 70000):
            with self.assertRaisesRegex(SystemExit, "ORION_PORT invalide"):
                api.main()


if __name__ == "__main__":
    unittest.main()
