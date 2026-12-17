import unittest
from types import SimpleNamespace

from orion_reasoning_budget import ReasoningBudget


def analysis(intent="general", normalized="bonjour", resolved_text="Bonjour"):
    return SimpleNamespace(
        intent=SimpleNamespace(value=intent),
        normalized=normalized,
        resolved_text=resolved_text,
    )


class ReasoningBudgetTests(unittest.TestCase):
    def test_simple_request_gets_compact_budget(self):
        budget = ReasoningBudget.for_analysis(analysis())
        self.assertEqual("compact", budget.profile)
        self.assertEqual(3000, budget.prompt_chars)
        self.assertEqual(128, budget.response_tokens)
        self.assertEqual(1, budget.memory_items)

    def test_complex_intent_gets_careful_but_bounded_budget(self):
        budget = ReasoningBudget.for_analysis(
            analysis("reasoning", "raisonnement etape par etape", "Explique pourquoi.")
        )
        self.assertEqual("careful", budget.profile)
        self.assertLessEqual(budget.prompt_chars, 4800)
        self.assertEqual(160, budget.response_tokens)

    def test_architecture_request_gets_structured_budget(self):
        budget = ReasoningBudget.for_analysis(
            analysis("explanation", "quel est le role de qwen", "Quel est le rôle de Qwen ?")
        )
        self.assertEqual("structured", budget.profile)
        self.assertEqual(192, budget.response_tokens)

    def test_long_request_is_bounded_without_rejecting_it(self):
        budget = ReasoningBudget.for_analysis(
            analysis("general", "demande longue", "x" * 900)
        )
        self.assertEqual("careful", budget.profile)
        self.assertGreaterEqual(budget.prompt_chars, 1000)
        self.assertLessEqual(budget.response_tokens, 256)


if __name__ == "__main__":
    unittest.main()
