"""Tests du contrat API documentaire."""
import unittest
from pathlib import Path
from unittest.mock import patch

import api
from api import OrionHandler


class FakeHandler:
    def __init__(self):
        self.response = None

    def _token_payload(self):
        return {"sub": "test"}

    @staticmethod
    def _allowed_document_path(_raw_path):
        return Path("/tmp/document-test.txt")

    def _send(self, status, payload):
        self.response = (status, payload)


class DocumentApiTests(unittest.TestCase):
    def test_import_duplicate_does_not_expose_private_managed_path(self):
        handler = FakeHandler()
        with patch.object(api, "import_document", return_value={
            "succes": False,
            "message": "Ce document existe déjà.",
            "id": 7,
            "chemin": "/data/data/com.termux/files/home/.orion_runtime/data/documents/originaux/private.txt",
        }):
            OrionHandler._document_import(handler, {"path": "/tmp/source.txt"})

        self.assertEqual(handler.response[0], 400)
        self.assertEqual(handler.response[1]["id"], 7)
        self.assertNotIn("chemin", handler.response[1])
        self.assertNotIn("/data/data/", str(handler.response[1]))


if __name__ == "__main__":
    unittest.main()
