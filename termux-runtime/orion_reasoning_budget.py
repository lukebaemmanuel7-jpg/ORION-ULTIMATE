"""Resource-aware reasoning budgets for constrained ORION deployments.

The budget limits prompt/context/output size; it does not claim to increase
model intelligence or perform hidden chain-of-thought reasoning.
"""
from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class ReasoningBudget:
    profile: str
    prompt_chars: int
    conversation_chars: int
    memory_chars: int
    memory_items: int
    response_tokens: int
    system_instruction: str

    @classmethod
    def for_analysis(cls, analysis) -> "ReasoningBudget":
        intent = str(getattr(getattr(analysis, "intent", None), "value", "general"))
        normalized = str(getattr(analysis, "normalized", ""))
        request_length = len(str(getattr(analysis, "resolved_text", "")))

        architecture_markers = (
            "architecture", "capacites", "fonctionnement", "composants",
            "role", "comment es tu construit",
        )
        careful_intents = {"reasoning", "coding", "planning", "comparison", "summarization"}
        if any(marker in normalized for marker in architecture_markers):
            profile = "structured"
            prompt_chars, conversation_chars = 4800, 500
            memory_chars, memory_items, response_tokens = 500, 2, 192
        elif intent in careful_intents or request_length > 700:
            profile = "careful"
            prompt_chars, conversation_chars = 4200, 450
            memory_chars, memory_items, response_tokens = 400, 2, 160
        else:
            profile = "compact"
            prompt_chars, conversation_chars = 3000, 300
            memory_chars, memory_items, response_tokens = 250, 1, 128

        return cls(
            profile=profile,
            prompt_chars=prompt_chars,
            conversation_chars=conversation_chars,
            memory_chars=memory_chars,
            memory_items=memory_items,
            response_tokens=response_tokens,
            system_instruction=(
                "Adapte la profondeur de la réponse aux capacités et ressources "
                "du modèle actif. Privilégie une réponse courte et exacte. "
                "Si la demande dépasse raisonnablement tes capacités, indique "
                "la limite et propose une étape plus simple. Ne prétends pas "
                "avoir effectué un raisonnement ou une vérification non réalisés."
            ),
        )
