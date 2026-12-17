import tempfile
import unittest
from pathlib import Path

from orion_memory import PortableMemoryRepository
from orion_termux_runtime import OrionTermuxRuntime


class FakeCipher:
    unlocked = True

    def repository(self, root):
        return PortableMemoryRepository(root)

    def encrypt_archive_blob(self, plaintext):
        return b"AEAD-TEST:" + plaintext[::-1]

    def decrypt_archive_blob(self, envelope):
        prefix = b"AEAD-TEST:"
        if not envelope.startswith(prefix):
            raise ValueError("invalid test envelope")
        return envelope[len(prefix):][::-1]


class FakeModel:
    def health(self):
        return True
    def generate(self, prompt):
        return "Réponse locale."


class EmptyProvider:
    provider_id = "empty"
    def search(self, query, limit):
        return []


class PrivateVaultIntegrationTests(unittest.TestCase):
    def test_private_file_is_encrypted_and_requires_unlocked_keyring(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=EmptyProvider())
            source = Path(root) / "schedule.txt"
            source.write_bytes(b"private schedule")
            try:
                with self.assertRaises(PermissionError):
                    runtime.archive_private_document(source)
                runtime.memory_cipher = FakeCipher()
                saved = runtime.archive_private_document(source, category="Schedule")
                encrypted_path = Path(saved["path"])
                self.assertNotEqual(source.read_bytes(), encrypted_path.read_bytes())
                self.assertEqual(source.read_bytes(), runtime.read_private_document(encrypted_path))
                export = Path(root) / "private-export.zip"
                result = runtime.export_private_encrypted(export)
                self.assertTrue(result["encrypted_only"])
                self.assertTrue(export.is_file())
            finally:
                runtime.close()


if __name__ == "__main__":
    unittest.main()
