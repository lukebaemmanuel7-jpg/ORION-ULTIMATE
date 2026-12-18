import hashlib
import json
import tempfile
import unittest
import zipfile
from unittest.mock import patch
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

    def test_knowledge_export_can_be_imported_and_verified_on_another_orion(self):
        with tempfile.TemporaryDirectory() as root:
            source_library = OrionKnowledgeLibrary(Path(root) / "source")
            source = Path(root) / "calculus.txt"
            source.write_text("Une dérivée mesure un taux de variation.", encoding="utf-8")
            source_library.import_knowledge_file(source, category="books")
            bundle = Path(root) / "knowledge.zip"
            source_library.export_knowledge(bundle)
            destination_library = OrionKnowledgeLibrary(Path(root) / "destination")
            result = destination_library.import_knowledge_export(bundle)
            self.assertEqual(2, result["imported"])
            restored = list((destination_library.knowledge / "Books").glob("*.txt"))
            self.assertEqual(1, len(restored))
            self.assertIn("taux de variation", restored[0].read_text(encoding="utf-8"))

    def test_document_import_rolls_back_file_when_sidecar_write_fails(self):
        with tempfile.TemporaryDirectory() as root:
            library = OrionKnowledgeLibrary(Path(root) / "orion")
            payload = b"knowledge note with a provenance sidecar"
            digest = hashlib.sha256(payload).hexdigest()
            original_write = library._atomic_write

            def fail_metadata(destination, content, mode=0o600):
                if destination.parent == library.metadata:
                    raise OSError("simulated sidecar failure")
                return original_write(destination, content, mode)

            with patch.object(library, "_atomic_write", side_effect=fail_metadata):
                with self.assertRaises(OSError):
                    library.import_knowledge_bytes(
                        "note.txt", payload, category="documents",
                        provenance="instrumentation-test",
                    )

            self.assertEqual([], list((library.knowledge / "Documents").glob("*.txt")))
            self.assertFalse((library.metadata / f"{digest}.json").exists())

    def test_invalid_late_archive_entry_publishes_no_earlier_files(self):
        with tempfile.TemporaryDirectory() as root:
            bundle = Path(root) / "partially-invalid.zip"
            first = b"valid first entry"
            second = b"invalid second entry"
            manifest = {
                "schema": "ORION-KNOWLEDGE-EXPORT-V1",
                "files": [
                    {"path": "Books/first.txt", "sha256": hashlib.sha256(first).hexdigest(),
                     "size_bytes": len(first)},
                    {"path": "Books/second.txt", "sha256": "0" * 64,
                     "size_bytes": len(second)},
                ],
            }
            with zipfile.ZipFile(bundle, "w") as archive:
                archive.writestr("MANIFEST.json", json.dumps(manifest))
                archive.writestr("KNOWLEDGE/Books/first.txt", first)
                archive.writestr("KNOWLEDGE/Books/second.txt", second)

            library = OrionKnowledgeLibrary(Path(root) / "destination")
            with self.assertRaises(ValueError):
                library.import_knowledge_export(bundle)
            self.assertEqual([], list((library.knowledge / "Books").glob("*.txt")))

    def test_knowledge_import_rejects_path_traversal(self):
        with tempfile.TemporaryDirectory() as root:
            bundle = Path(root) / "malicious.zip"
            payload = b"outside"
            manifest = {
                "schema": "ORION-KNOWLEDGE-EXPORT-V1",
                "files": [{"path": "../escape.txt", "sha256": hashlib.sha256(payload).hexdigest(),
                           "size_bytes": len(payload)}],
            }
            with zipfile.ZipFile(bundle, "w") as archive:
                archive.writestr("MANIFEST.json", json.dumps(manifest))
                archive.writestr("KNOWLEDGE/../escape.txt", payload)
            library = OrionKnowledgeLibrary(Path(root) / "destination")
            with self.assertRaises(ValueError):
                library.import_knowledge_export(bundle)
            self.assertFalse((Path(root) / "escape.txt").exists())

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
