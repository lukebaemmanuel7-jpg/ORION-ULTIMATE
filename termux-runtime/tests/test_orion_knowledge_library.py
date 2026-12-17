import hashlib
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from orion_knowledge_library import OrionKnowledgeLibrary


class KnowledgeLibraryTests(unittest.TestCase):
    def test_initializes_separate_knowledge_private_and_export_trees(self):
        with tempfile.TemporaryDirectory() as root:
            library = OrionKnowledgeLibrary(root)
            status = library.status()
            self.assertTrue(status["available"])
            self.assertTrue(status["private_separated"])
            self.assertFalse(status["private_plaintext_import"])
            self.assertTrue((library.root / "KNOWLEDGE" / "Books").is_dir())
            self.assertTrue((library.root / "PRIVATE" / "Secrets").is_dir())
            self.assertTrue((library.root / "EXPORTS" / "Knowledge").is_dir())

    def test_imports_knowledge_with_hash_and_provenance_manifest(self):
        with tempfile.TemporaryDirectory() as root:
            source = Path(root) / "algebre.pdf"
            source.write_bytes(b"%PDF-1.4 sample knowledge")
            library = OrionKnowledgeLibrary(Path(root) / "orion")
            result = library.import_knowledge_file(source, category="books")
            self.assertEqual(hashlib.sha256(source.read_bytes()).hexdigest(), result["sha256"])
            self.assertTrue(Path(result["path"]).is_file())
            metadata = library.metadata / (result["sha256"] + ".json")
            self.assertEqual(result["sha256"], json.loads(metadata.read_text())["sha256"])

    def test_rejects_unsupported_format_and_symbolic_link(self):
        with tempfile.TemporaryDirectory() as root:
            library = OrionKnowledgeLibrary(Path(root) / "orion")
            bad = Path(root) / "malware.exe"
            bad.write_bytes(b"not a book")
            with self.assertRaises(ValueError):
                library.import_knowledge_file(bad)
            link = Path(root) / "linked.pdf"
            real = Path(root) / "real.pdf"
            real.write_bytes(b"pdf")
            link.symlink_to(real)
            with self.assertRaises(ValueError):
                library.import_knowledge_file(link)

    def test_private_import_requires_encryptor_and_stores_ciphertext_only(self):
        with tempfile.TemporaryDirectory() as root:
            library = OrionKnowledgeLibrary(root)
            plaintext = b"private schedule and personal notes"
            encrypted = b"TEST-AEAD:" + plaintext[::-1]
            result = library.store_private_encrypted_blob(
                "schedule", plaintext, encryptor=lambda value: b"TEST-AEAD:" + value[::-1]
            )
            stored = Path(result["path"]).read_bytes()
            self.assertTrue(result["encrypted"])
            self.assertNotEqual(plaintext, stored)
            self.assertEqual(encrypted, stored)
            with self.assertRaises(ValueError):
                library.store_private_encrypted_blob("bad", plaintext, encryptor=None)

    def test_private_export_contains_only_encrypted_blobs(self):
        with tempfile.TemporaryDirectory() as root:
            library = OrionKnowledgeLibrary(root)
            plaintext = b"private secret"
            library.store_private_encrypted_blob(
                "secret", plaintext, encryptor=lambda value: b"AEAD:" + value[::-1]
            )
            target = Path(root) / "exports" / "private.zip"
            result = library.export_private_encrypted(target)
            self.assertTrue(result["encrypted_only"])
            with zipfile.ZipFile(target) as archive:
                self.assertTrue(all("PRIVATE_ENCRYPTED/" in name or name == "MANIFEST.json"
                                    for name in archive.namelist()))
                self.assertNotIn(plaintext, archive.read(archive.namelist()[0]))

    def test_knowledge_export_excludes_private_directory(self):
        with tempfile.TemporaryDirectory() as root:
            library = OrionKnowledgeLibrary(root)
            source = Path(root) / "book.txt"
            source.write_text("Pythagore", encoding="utf-8")
            library.import_knowledge_file(source, category="books")
            private = library.private / "Secrets" / "private.orionenc"
            private.write_bytes(b"ciphertext")
            target = Path(root) / "exports" / "knowledge.zip"
            result = library.export_knowledge(target)
            self.assertFalse(result["includes_private"])
            with zipfile.ZipFile(target) as archive:
                names = archive.namelist()
                self.assertTrue(any(name.startswith("KNOWLEDGE/Books/") for name in names))
                self.assertFalse(any("PRIVATE" in name for name in names))
                manifest = json.loads(archive.read("MANIFEST.json"))
                self.assertGreaterEqual(len(manifest["files"]), 2)  # document plus provenance metadata


if __name__ == "__main__":
    unittest.main()
