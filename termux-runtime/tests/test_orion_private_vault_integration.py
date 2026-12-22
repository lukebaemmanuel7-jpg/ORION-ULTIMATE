import tempfile
import unittest
from pathlib import Path

from orion_memory import PortableMemoryRepository
from orion_termux_runtime import OrionTermuxRuntime


class FakeCipher:
    unlocked = True

    def encrypt_record(self, plaintext):
        return b"AEAD-RECORD:" + plaintext[::-1]

    def decrypt_record(self, envelope):
        prefix = b"AEAD-RECORD:"
        if not envelope.startswith(prefix):
            raise ValueError("invalid record envelope")
        return envelope[len(prefix):][::-1]

    def repository(self, root):
        return PortableMemoryRepository(
            root, encrypt_record=self.encrypt_record, decrypt_record=self.decrypt_record
        )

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
    def test_communication_preferences_persist_only_as_encrypted_private_profile(self):
        with tempfile.TemporaryDirectory() as root:
            cipher = FakeCipher()
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=EmptyProvider())
            try:
                runtime.memory_cipher = cipher
                self.assertFalse(runtime.save_communication_preferences(
                    ["Tutoiement", "Réponses directes"], explicitly_approved=False
                ))
                self.assertTrue(runtime.save_communication_preferences(
                    ["Tutoiement", "Réponses directes"], explicitly_approved=True
                ))
                profile_path = runtime._communication_profile_path()
                self.assertTrue(profile_path.is_file())
                self.assertNotIn("Réponses directes".encode("utf-8"), profile_path.read_bytes())
            finally:
                runtime.close()
            restored = OrionTermuxRuntime(
                root, model=FakeModel(), search_provider=EmptyProvider(), memory_cipher=cipher
            )
            try:
                self.assertEqual(("Tutoiement", "Réponses directes"), restored.language_profile.user_preferences)
                self.assertIn("Réponses directes", restored.language_profile.system_guidance())
            finally:
                restored.close()

    def test_personal_facts_require_opt_in_and_are_encrypted_at_rest(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(), search_provider=EmptyProvider(), memory_cipher=FakeCipher()
            )
            try:
                with self.assertRaises(PermissionError):
                    runtime.save_private_fact("Emploi du temps privé", explicitly_approved=True)
                self.assertTrue(runtime.enable_private_memory(explicitly_requested=True))
                self.assertTrue(runtime.save_private_fact(
                    "Mon emploi du temps est personnel.", explicitly_approved=True
                ))
                self.assertEqual(1, runtime.memory.count("PERSONAL"))
                personal_dir = Path(root) / "data" / "memory" / "personal"
                stored = next(personal_dir.glob("*.ormem")).read_bytes()
                self.assertNotIn(b"emploi du temps", stored.lower())
                found = runtime.search_private_memory("emploi du temps")
                self.assertEqual(1, len(found))
            finally:
                runtime.close()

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
