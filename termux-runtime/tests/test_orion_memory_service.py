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
        self.crypto = OrionMemoryEncryption(
            self.root / "data" / "security" / "memory-keyring.json"
        )
        self.crypto.initialize("test-only-memory-passphrase")

    def tearDown(self):
        self.crypto.lock()
        self.temp.cleanup()

    def secure_service(self, **kwargs):
        options = {
            "personal_memory_enabled": True,
            "memory_cipher": self.crypto,
        }
        options.update(kwargs)
        return OrionMemoryService(self.root, **options)

    def test_personal_memory_requires_explicit_request_and_enabled_setting(self):
        disabled = OrionMemoryService(self.root, personal_memory_enabled=False)
        self.assertFalse(disabled.remember_explicit_personal("Fact", explicitly_requested=True))
        plaintext_enabled = OrionMemoryService(self.root, personal_memory_enabled=True)
        self.assertFalse(plaintext_enabled.remember_explicit_personal("Fact", explicitly_requested=True))
        enabled = self.secure_service()
        self.assertFalse(enabled.remember_explicit_personal("Fact", explicitly_requested=False))
        self.assertTrue(enabled.remember_explicit_personal("Fact", explicitly_requested=True))
        self.assertEqual(1, enabled.count("PERSONAL"))

    def test_conversation_turn_is_saved_only_with_opt_in_and_encryption(self):
        plaintext = OrionMemoryService(self.root, personal_memory_enabled=True)
        self.assertFalse(plaintext.save_conversation_turn("user", "Ne pas stocker"))
        self.assertEqual(0, plaintext.count("CONVERSATION"))

        service = self.secure_service()
        self.assertTrue(service.save_conversation_turn("user", "Explique la photosynthèse", now_epoch_ms=10))
        self.assertTrue(service.save_conversation_turn("assistant", "La photosynthèse utilise la lumière", now_epoch_ms=11))
        self.assertEqual(2, service.count("CONVERSATION"))

    def test_same_millisecond_conversation_turns_keep_user_before_assistant(self):
        service = self.secure_service()
        self.assertTrue(service.save_conversation_turn("assistant", "Réponse", now_epoch_ms=100))
        self.assertTrue(service.save_conversation_turn("user", "Question", now_epoch_ms=100))
        history = service.recent_conversations(10)
        roles = [next(tag for tag in record.tags if tag in {"user", "assistant"}) for record in history]
        self.assertEqual(["user", "assistant"], roles)

    def test_oversized_conversation_turn_is_rejected_without_truncation(self):
        service = self.secure_service()
        self.assertFalse(service.save_conversation_turn("user", "x" * 10_001, now_epoch_ms=100))
        self.assertEqual(0, service.count("CONVERSATION"))

    def test_repeated_identical_conversation_turns_are_not_overwritten(self):
        service = self.secure_service()
        self.assertTrue(service.save_conversation_turn("user", "Bonjour ORION.", now_epoch_ms=100))
        self.assertTrue(service.save_conversation_turn("user", "Bonjour ORION.", now_epoch_ms=101))
        self.assertEqual(2, service.count("CONVERSATION"))
        history = service.recent_conversations(10)
        self.assertEqual([100, 101], [record.created_at_ms for record in history])
        self.assertEqual({"user"}, {record.tags[-1] for record in history})

    def test_context_search_is_ranked_and_personal_is_excluded_by_default(self):
        service = self.secure_service()
        service.remember_explicit_personal("Mon sujet privé", explicitly_requested=True)
        service.repository.upsert(__import__("orion_memory").make_record(
            "KNOWLEDGE", "science", "Photosynthèse", "La photosynthèse convertit la lumière",
            tags=("biologie",), now_epoch_ms=20
        ))
        results = service.search_context("photosynthèse lumière")
        self.assertEqual(["KNOWLEDGE"], [record.domain for record in results])
        private = service.search_context("sujet privé", include_personal=True)
        self.assertEqual(["PERSONAL"], [record.domain for record in private])



    def test_context_search_cannot_bypass_personal_opt_out_with_allowed_domains(self):
        service = self.secure_service()
        self.assertTrue(service.remember_explicit_personal(
            "Mon dossier confidentiel", explicitly_requested=True
        ))
        self.assertTrue(service.save_conversation_turn("user", "Question privée", now_epoch_ms=50))

        disabled = OrionMemoryService(
            self.root, personal_memory_enabled=False, memory_cipher=self.crypto
        )
        results = disabled.search_context(
            "privée",
            allowed_domains={"PERSONAL", "CONVERSATION"},
            include_personal=True,
        )
        self.assertEqual([], results)

    def test_context_search_requires_encryption_for_personal_domains(self):
        plain_root = self.root / "plaintext"
        plain = OrionMemoryService(plain_root, personal_memory_enabled=True)
        from orion_memory import make_record
        self.assertTrue(plain.repository.upsert(make_record(
            "PERSONAL", "profile", "Private profile", "Private profile content",
            now_epoch_ms=1,
        )))
        self.assertTrue(plain.repository.upsert(make_record(
            "CONVERSATION", "conversation", "Private turn", "Private conversation content",
            now_epoch_ms=2,
        )))
        results = plain.search_context(
            "private",
            allowed_domains={"PERSONAL", "CONVERSATION"},
            include_personal=True,
        )
        self.assertEqual([], results)

    def test_conversation_knowledge_note_requires_encrypted_personal_opt_in(self):
        plaintext = OrionMemoryService(self.root, personal_memory_enabled=True)
        self.assertFalse(plaintext.remember_knowledge_note(
            "Préférence", "Répondre en français", source="conversation:user",
            explicitly_approved=True,
        ))
        service = self.secure_service()
        self.assertFalse(service.remember_knowledge_note(
            "Préférence", "Répondre en français", source="conversation:user",
            explicitly_approved=False,
        ))
        self.assertTrue(service.remember_knowledge_note(
            "Préférence", "Répondre en français", source="conversation:user",
            explicitly_approved=True,
        ))
        self.assertEqual(1, service.count("KNOWLEDGE"))

    def test_calculation_memory_requires_explicit_selection_and_encryption(self):
        service = self.secure_service()
        self.assertFalse(service.remember_calculation("2 + 2", "4"))
        self.assertTrue(service.remember_calculation(
            "2 + 2", "4", explicitly_selected=True
        ))
        plaintext = OrionMemoryService(self.root / "plain-calculations", personal_memory_enabled=True)
        self.assertFalse(plaintext.remember_calculation(
            "2 + 2", "4", explicitly_selected=True
        ))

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
        disabled = OrionMemoryService(self.root)
        self.assertFalse(disabled.remember_web_research(result, explicitly_selected=False))
        self.assertTrue(disabled.remember_web_research(result, explicitly_selected=True))
        record = disabled.repository.search(domains=("KNOWLEDGE",), limit=5)[0]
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
        opted_in = OrionMemoryService(self.root, knowledge_auto_save_enabled=True)
        self.assertTrue(opted_in.remember_web_research(result, explicitly_selected=False))
        low = SimpleNamespace(**{**result.__dict__, "relevance": 0.1})
        self.assertFalse(opted_in.remember_web_research(low, explicitly_selected=False))


    def test_document_chunks_require_explicit_selection_and_valid_fingerprint(self):
        import sys
        sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
        from orion_documents import DocumentProcessor
        plaintext = OrionMemoryService(self.root, personal_memory_enabled=True)
        document = DocumentProcessor().process("notes.txt", b"Document content and information.")
        chunk = document.chunks[0]
        self.assertFalse(plaintext.remember_document_chunk(
            "notes.txt", document.language.value, chunk, explicitly_selected=True
        ))

        service = self.secure_service()
        self.assertFalse(service.remember_document_chunk(
            "notes.txt", document.language.value, chunk, explicitly_selected=False
        ))
        self.assertTrue(service.remember_document_chunk(
            "notes.txt", document.language.value, chunk, explicitly_selected=True
        ))
        self.assertEqual(1, service.count("DOCUMENT"))
        self.assertTrue(service.remember_document_chunk(
            r"C:\\temp\\résumé.txt", document.language.value, chunk, explicitly_selected=True
        ))
        self.assertEqual(2, service.count("DOCUMENT"))
        tampered = type(chunk)(chunk.id, chunk.index, "tampered", chunk.fingerprint)
        self.assertFalse(service.remember_document_chunk("notes.txt", document.language.value, tampered,
                                                         explicitly_selected=True))

if __name__ == "__main__":
    unittest.main()
