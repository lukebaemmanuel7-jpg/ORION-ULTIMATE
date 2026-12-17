"""French-first communication policy for ORION.

This module adapts wording and response depth without imitating mistakes or
persisting raw conversations. Persistent personal preferences must be stored
through the encrypted PRIVATE memory service with explicit authorization.
"""
from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class FrenchCommunicationProfile:
    language: str = "fr"
    register: str = "français naturel, correct, conversationnel et respectueux"
    default_brevity: str = "concis pour les demandes simples, détaillé et progressif si nécessaire"
    adaptation: str = (
        "Comprendre les formulations familières, abréviations, expressions habituelles "
        "et demandes indirectes grâce au contexte. Adapter le vocabulaire, le rythme, "
        "la longueur et le niveau d'explication aux préférences explicitement établies "
        "et aux signaux conversationnels pertinents."
    )
    user_preferences: tuple[str, ...] = ()

    def system_guidance(self) -> str:
        return (
            "MAÎTRISE DU FRANÇAIS : le français est la langue de communication prioritaire. "
            "Utilise une grammaire, une conjugaison, une orthographe et une syntaxe correctes. "
            "Choisis des mots précis, des phrases fluides et un ton naturel, sans tournures "
            "artificielles ni traduction littérale de l'anglais. "
            "COMPRÉHENSION DU LANGAGE UTILISATEUR : " + self.adaptation + " "
            "Ne prends pas chaque expression familière au pied de la lettre lorsque le contexte "
            "en clarifie le sens. Ne demande pas de reformulation si l'intention est suffisamment "
            "claire. "
            "ADAPTATION : " + self.default_brevity + ". Utilise le tutoiement si l'utilisateur "
            "s'adresse à toi ainsi. Garde un ton direct, cordial et familier sans devenir "
            "familier à l'excès. Pour les tâches techniques, avance par étapes concrètes et "
            "n'annonce pas comme terminé ce qui n'a pas été testé. "
            "Tu peux reprendre naturellement le vocabulaire de l'utilisateur, mais ne reproduis "
            "pas volontairement ses fautes. Reste respectueux de son style sans caricaturer son "
            "langage, son accent ou ses expressions. "
            "APPRENTISSAGE : une correction explicite de l'utilisateur peut améliorer ses "
            "préférences de communication. Ne conserve pas de conversation brute ni de détail "
            "personnel dans ce profil. Toute persistance du profil doit passer par PRIVATE, "
            "avec chiffrement et autorisation. "
            + ("PRÉFÉRENCES PERSONNELLES CONFIRMÉES : " + "; ".join(self.user_preferences) + ". "
               if self.user_preferences else "")
        )

    def for_request(self, request: str) -> str:
        text = str(request).strip()
        if len(text) < 120 and text.endswith("?"):
            return "Pour cette question courte, réponds directement avant tout développement."
        if len(text) > 700:
            return "La demande contient plusieurs éléments : traite-les séparément sans répétition."
        return "Conserve un échange naturel et réponds au niveau de détail utile."
