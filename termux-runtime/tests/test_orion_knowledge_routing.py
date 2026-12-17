import tempfile
import unittest
from types import SimpleNamespace

from orion_web_research import should_fallback_to_web
from orion_termux_runtime import OrionTermuxRuntime
from orion_memory import make_record


class EmptyProvider:
    provider_id = "empty-test"
    def search(self, query, limit):
        return []


class FakeModel:
    def health(self):
        return True
    def generate(self, prompt):
        self.last_prompt = prompt
        return "Réponse appuyée sur la référence locale."


class KnowledgeRoutingTests(unittest.TestCase):
    def analysis(self, intent, query, risk="none"):
        return SimpleNamespace(
            intent=SimpleNamespace(value=intent),
            risk=SimpleNamespace(value=risk),
            normalized=query,
        )

    def test_factual_and_specialized_questions_route_online_first(self):
        for intent, query in (
            ("explanation", "explique le fonctionnement des antennes"),
            ("reasoning", "pourquoi les satellites restent en orbite"),
            ("comparison", "difference entre fibre optique et cuivre"),
            ("general", "qui a découvert les lois de l electromagnétisme"),
        ):
            with self.subTest(intent=intent, query=query):
                self.assertTrue(should_fallback_to_web(self.analysis(intent, query), ""))

    def test_private_and_ordinary_conversation_are_not_routed_online(self):
        self.assertFalse(should_fallback_to_web(
            self.analysis("general", "parle moi de moi et de mes préférences"), ""
        ))
        self.assertFalse(should_fallback_to_web(
            self.analysis("greeting", "bonjour comment vas tu"), ""
        ))
        self.assertFalse(should_fallback_to_web(
            self.analysis("explanation", "mot de passe de mon compte", "sensitive"), ""
        ))

    def test_offline_basic_explanation_may_use_qwen_with_uncertainty_label(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=EmptyProvider())
            try:
                answer = runtime.respond("Explique la télécommunication.")
                self.assertIn("Réponse appuyée", answer)
                self.assertIn("non vérifiée", answer)
                self.assertIn("connaissance interne qwen", model.last_prompt.casefold())
            finally:
                runtime.close()

    def test_offline_advanced_reasoning_is_not_forced_through_qwen(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=EmptyProvider())
            try:
                answer = runtime.respond("Démontre rigoureusement cette équation différentielle.")
                self.assertIn("Aucune référence locale", answer)
                self.assertFalse(hasattr(model, "last_prompt"))
            finally:
                runtime.close()

    def test_offline_research_uses_local_knowledge_before_qwen(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=EmptyProvider())
            try:
                record = make_record(
                    "KNOWLEDGE", "reference", "Propagation des ondes radio",
                    "Les ondes radio se propagent dans l'espace et peuvent être réfléchies, diffractées ou absorbées.",
                    source="ouvrage:telecommunications",
                    tags=("radio", "telecommunications", "offline"),
                    importance=80, now_epoch_ms=1_800_000_000_000,
                )
                self.assertTrue(runtime.memory.repository.upsert(record))
                answer = runtime.answer_web_research("comment se propagent les ondes radio")
                self.assertIn("référence locale", answer.casefold())
                self.assertIn("Propagation des ondes radio", model.last_prompt)
            finally:
                runtime.close()


if __name__ == "__main__":
    unittest.main()
