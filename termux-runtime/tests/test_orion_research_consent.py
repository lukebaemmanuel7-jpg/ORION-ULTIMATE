import tempfile
import unittest
from pathlib import Path

from orion_termux_runtime import OrionTermuxRuntime
from orion_web_research import SearchHit


class RelevantProvider:
    provider_id = "test-provider"

    def search(self, query, limit):
        return [SearchHit(
            "https://www.itu.int/telecommunications/mobile-antennas",
            "Télécommunications antennes réseaux mobiles",
            "Les antennes assurent la transmission des signaux dans les réseaux mobiles et les télécommunications.",
            self.provider_id,
        )]


class IrrelevantProvider:
    provider_id = "test-provider"

    def search(self, query, limit):
        return [SearchHit(
            "https://example.org/unrelated",
            "Histoire de la peinture",
            "Présentation de courants artistiques et de peintres européens.",
            self.provider_id,
        )]


class FakeModel:
    def health(self):
        return True

    def generate(self, prompt):
        self.last_prompt = prompt
        return "Les éléments consultés expliquent le rôle des antennes dans les réseaux mobiles."


class ResearchConsentTests(unittest.TestCase):
    def test_new_relevant_research_is_proposed_but_not_saved_before_consent(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=RelevantProvider())
            try:
                answer = runtime.answer_web_research("télécommunications antennes réseaux mobiles")
                self.assertIn("Souhaites-tu", answer)
                self.assertIn("Sources examinées", answer)
                research_dir = runtime.knowledge_library.knowledge / "Research"
                self.assertEqual([], list(research_dir.glob("*.md")))
                self.assertEqual(0, runtime.memory.count("KNOWLEDGE"))
            finally:
                runtime.close()

    def test_explicit_yes_saves_research_to_library_and_memory(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=RelevantProvider())
            try:
                runtime.answer_web_research("télécommunications antennes réseaux mobiles")
                confirmation = runtime.respond("oui")
                self.assertIn("1 source(s)", confirmation)
                research_dir = runtime.knowledge_library.knowledge / "Research"
                files = list(research_dir.glob("*.md"))
                self.assertEqual(2, len(files))
                contents = {path: path.read_text(encoding="utf-8") for path in files}
                dossier_files = [path for path, value in contents.items() if "Dossier de recherche ORION" in value]
                source_files = [path for path, value in contents.items() if "Empreinte :" in value]
                self.assertEqual(1, len(dossier_files))
                self.assertEqual(1, len(source_files))
                saved = contents[source_files[0]]
                dossier = contents[dossier_files[0]]
                self.assertIn("Dossier de recherche ORION", dossier)
                self.assertIn("Synthèse ORION", dossier)
                self.assertIn("https://www.itu.int/telecommunications/mobile-antennas", saved)
                self.assertIn("Empreinte :", saved)
                self.assertEqual(1, runtime.memory.count("KNOWLEDGE"))
            finally:
                runtime.close()

    def test_partial_archive_failure_keeps_consent_proposal_retryable(self):
        from unittest.mock import patch

        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=RelevantProvider())
            try:
                runtime.answer_web_research("télécommunications antennes réseaux mobiles")
                with patch.object(runtime, "_archive_research_result", side_effect=OSError("simulated write failure")):
                    first = runtime.resolve_pending_research_consent(True)
                self.assertIn("reste en attente", first)
                self.assertIsNotNone(runtime._pending_research_proposal)
                self.assertEqual(0, runtime.memory.count("KNOWLEDGE"))

                second = runtime.resolve_pending_research_consent(True)
                self.assertIn("1 source(s)", second)
                self.assertIsNone(runtime._pending_research_proposal)
                self.assertEqual(1, runtime.memory.count("KNOWLEDGE"))
                research_files = list((runtime.knowledge_library.knowledge / "Research").glob("*.md"))
                self.assertEqual(2, len(research_files))
            finally:
                runtime.close()

    def test_explicit_no_discards_proposal_without_saving(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=RelevantProvider())
            try:
                runtime.answer_web_research("télécommunications antennes réseaux mobiles")
                confirmation = runtime.respond("non merci")
                self.assertIn("n'enregistre pas", confirmation)
                self.assertEqual(0, runtime.memory.count("KNOWLEDGE"))
                research_dir = runtime.knowledge_library.knowledge / "Research"
                self.assertEqual([], list(research_dir.glob("*.md")))
            finally:
                runtime.close()

    def test_already_archived_research_is_not_proposed_again(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=RelevantProvider())
            try:
                first = runtime.answer_web_research("télécommunications antennes réseaux mobiles")
                self.assertIn("Souhaites-tu", first)
                runtime.respond("oui")
                second = runtime.answer_web_research("télécommunications antennes réseaux mobiles")
                self.assertNotIn("Souhaites-tu", second)
                self.assertIsNone(runtime._pending_research_proposal)
            finally:
                runtime.close()

    def test_irrelevant_search_does_not_trigger_a_save_prompt(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=IrrelevantProvider())
            try:
                answer = runtime.answer_web_research("télécommunications antennes réseaux mobiles")
                self.assertNotIn("Souhaites-tu", answer)
                self.assertIsNone(runtime._pending_research_proposal)
            finally:
                runtime.close()

    def test_runtime_rejects_automatic_web_save_configuration(self):
        with tempfile.TemporaryDirectory() as root:
            with self.assertRaisesRegex(ValueError, "demander l'accord"):
                OrionTermuxRuntime(
                    root, model=FakeModel(), search_provider=RelevantProvider(),
                    knowledge_auto_save_enabled=True,
                )

    def test_personal_search_is_not_offered_for_public_knowledge_archive(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=RelevantProvider())
            try:
                answer = runtime.answer_web_research("cherche des informations sur mon adresse personnelle")
                self.assertNotIn("Souhaites-tu", answer)
                self.assertIsNone(runtime._pending_research_proposal)
                self.assertEqual(0, runtime.memory.count("KNOWLEDGE"))
            finally:
                runtime.close()

    def test_auto_save_is_disabled_by_default(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=RelevantProvider())
            try:
                self.assertFalse(runtime.memory.knowledge_auto_save_enabled)
                self.assertTrue(runtime.status()["web_research"]["ask_before_saving_new_research"])
                self.assertFalse(runtime.status()["web_research"]["auto_save_relevant_results"])
            finally:
                runtime.close()


if __name__ == "__main__":
    unittest.main()
