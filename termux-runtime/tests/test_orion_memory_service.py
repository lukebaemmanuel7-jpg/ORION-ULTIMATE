import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_memory_service import OrionMemoryService
from orion_memory_crypto import OrionMemoryEncryption


class OrionMemoryServiceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.crypto = OrionMemoryEncryption(self.root / "data" / "security" / "memory-keyring.json")
        self.crypto.initialize("correct horse battery staple")

    def service(self, **options):
        return OrionMemoryService(self.root, memory_cipher=self.crypto, **options)

    def tearDown(self):
        self.temp.cleanup()

    def test_personal_memory_requires_explicit_request_and_enabled_setting(self):
        disabled = self.service(personal_memory_enabled=False)
        self.assertFalse(disabled.remember_explicit_personal("Fact", explicitly_requested=True))
        enabled = self.service(personal_memory_enabled=True)
        self.assertFalse(enabled.remember_explicit_personal("Fact", explicitly_requested=False))
        self.assertTrue(enabled.remember_explicit_personal("Fact", explicitly_requested=True))
        self.assertEqual(1, enabled.count("PERSONAL"))

    def test_conversation_turn_is_saved_in_conversation_domain(self):
        service = self.service(conversation_memory_enabled=True)
        self.assertTrue(service.save_conversation_turn("user", "Explique la photosynthèse", explicitly_requested=True, now_epoch_ms=10))
        self.assertTrue(service.save_conversation_turn("assistant", "La photosynthèse utilise la lumière", explicitly_requested=True, now_epoch_ms=11))
        self.assertEqual(2, service.count("CONVERSATION"))

    def test_same_millisecond_conversation_turns_keep_user_before_assistant(self):
        service = self.service(conversation_memory_enabled=True)
        self.assertTrue(service.save_conversation_turn("assistant", "Réponse", explicitly_requested=True, now_epoch_ms=100))
        self.assertTrue(service.save_conversation_turn("user", "Question", explicitly_requested=True, now_epoch_ms=100))
        history = service.recent_conversations(10)
        roles = [next(tag for tag in record.tags if tag in {"user", "assistant"}) for record in history]
        self.assertEqual(["user", "assistant"], roles)

    def test_oversized_conversation_turn_is_rejected_without_truncation(self):
        service = self.service(conversation_memory_enabled=True)
        self.assertFalse(service.save_conversation_turn("user", "x" * 10_001, explicitly_requested=True, now_epoch_ms=100))
        self.assertEqual(0, service.count("CONVERSATION"))

    def test_repeated_identical_conversation_turns_are_not_overwritten(self):
        service = self.service(conversation_memory_enabled=True)
        self.assertTrue(service.save_conversation_turn("user", "Bonjour ORION.", explicitly_requested=True, now_epoch_ms=100))
        self.assertTrue(service.save_conversation_turn("user", "Bonjour ORION.", explicitly_requested=True, now_epoch_ms=101))
        self.assertEqual(2, service.count("CONVERSATION"))
        history = service.recent_conversations(10)
        self.assertEqual([100, 101], [record.created_at_ms for record in history])
        self.assertEqual({"user"}, {record.tags[-1] for record in history})

    def test_context_search_is_ranked_and_personal_is_excluded_by_default(self):
        service = self.service(personal_memory_enabled=True)
        service.remember_explicit_personal("Mon sujet privé", explicitly_requested=True)
        service.remember_knowledge_note(
            "Photosynthèse", "La photosynthèse convertit la lumière",
            source="test://science", category="science", explicitly_approved=True
        )
        results = service.search_context("photosynthèse lumière")
        self.assertEqual(["KNOWLEDGE"], [record.domain for record in results])
        private = service.search_context("sujet privé", include_personal=True)
        self.assertEqual(["PERSONAL"], [record.domain for record in private])




    def test_conversation_memory_is_off_by_default_and_requires_per_turn_approval(self):
        disabled = self.service()
        self.assertFalse(disabled.save_conversation_turn("user", "Question", explicitly_requested=True))
        self.assertEqual([], disabled.recent_conversations())
        enabled = self.service(conversation_memory_enabled=True)
        self.assertFalse(enabled.save_conversation_turn("user", "Question"))
        self.assertTrue(enabled.save_conversation_turn("user", "Question", explicitly_requested=True))
        self.assertEqual(1, len(enabled.recent_conversations()))

    def test_calculations_require_approval_or_separate_knowledge_autosave_opt_in(self):
        service = self.service()
        self.assertFalse(service.remember_calculation("1+1", "2"))
        self.assertTrue(service.remember_calculation("1+1", "2", explicitly_approved=True))
        auto = self.service(knowledge_auto_save_enabled=True)
        self.assertTrue(auto.remember_calculation("2+2", "4"))


    def test_backup_and_restore_require_explicit_user_action(self):
        service = self.service()
        with self.assertRaises(RuntimeError):
            service.backup_memory()
        backup = service.backup_memory(explicitly_requested=True)
        self.assertIsInstance(backup, dict)
        with self.assertRaises(RuntimeError):
            service.restore_memory_backup(self.root / "backups", explicitly_requested=False)

    def test_plaintext_repository_fallback_is_disabled_without_cipher(self):
        service = OrionMemoryService(self.root / "no-cipher")
        self.assertFalse(service.remember_explicit_personal("Fact", explicitly_requested=True))
        self.assertFalse(service.save_conversation_turn("user", "Question", explicitly_requested=True))
        self.assertEqual([], service.search_context("anything"))
        self.assertEqual(0, service.count())
        self.assertFalse(service.integrity_report()["fully_encrypted"])

    def test_web_knowledge_requires_selection_or_explicit_auto_save_and_keeps_provenance(self):
        import hashlib
        from types import SimpleNamespace

        title = "5G mobile networks"
        snippet = "Deployment of mobile 5G networks and coverage."
        fingerprint = hashlib.sha256((title.casefold() + "\n" + snippet.casefold()).encode("utf-8")).hexdigest()
        result = SimpleNamespace(
            canonical_url="https://example.org/5g?utm_source=tracker",
            title=title, snippet=snippet, provider_id="duckduckgo-html",
            relevance=0.9, fingerprint=fingerprint, collected_at=100.0, published_at=None,
        )
        disabled = self.service()
        self.assertFalse(disabled.remember_web_research(result, explicitly_selected=False))
        self.assertTrue(disabled.remember_web_research(result, explicitly_selected=True))
        record = disabled.search_context("5G mobile networks", allowed_domains=("KNOWLEDGE",), limit=5)[0]
        self.assertEqual("https://example.org/5g", record.source)
        self.assertIn("Fournisseur : duckduckgo-html", record.content)
        self.assertIn(fingerprint, record.content)

    def test_auto_save_is_off_by_default_and_requires_relevance(self):
        import hashlib
        from types import SimpleNamespace

        title, snippet = "Research", "A relevant research snippet."
        fingerprint = hashlib.sha256((title.casefold() + "\n" + snippet.casefold()).encode("utf-8")).hexdigest()
        result = SimpleNamespace(
            canonical_url="https://example.org/research", title=title, snippet=snippet,
            provider_id="test", relevance=0.9, fingerprint=fingerprint,
            collected_at=10.0, published_at=None,
        )
        opted_in = self.service(knowledge_auto_save_enabled=True)
        self.assertTrue(opted_in.remember_web_research(result, explicitly_selected=False))
        low = SimpleNamespace(**{**result.__dict__, "relevance": 0.1})
        self.assertFalse(opted_in.remember_web_research(low, explicitly_selected=False))


    def test_document_chunks_require_explicit_selection_and_valid_fingerprint(self):
        import sys
        sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
        from orion_documents import DocumentProcessor
        service = self.service()
        document = DocumentProcessor().process("notes.txt", b"Document content and information.")
        chunk = document.chunks[0]
        self.assertFalse(service.remember_document_chunk("notes.txt", document.language.value, chunk,
                                                          explicitly_selected=False))
        self.assertTrue(service.remember_document_chunk("notes.txt", document.language.value, chunk,
                                                         explicitly_selected=True))
        self.assertEqual(1, service.count("DOCUMENT"))
        self.assertTrue(service.remember_document_chunk(r"C:\\temp\\résumé.txt", document.language.value, chunk,
                                                         explicitly_selected=True))
        self.assertEqual(2, service.count("DOCUMENT"))
        tampered = type(chunk)(chunk.id, chunk.index, "tampered", chunk.fingerprint)
        self.assertFalse(service.remember_document_chunk("notes.txt", document.language.value, tampered,
                                                         explicitly_selected=True))

if __name__ == "__main__":
    unittest.main()
