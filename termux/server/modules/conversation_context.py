"""Résolution prudente des suivis courts à partir du dernier échange."""
from __future__ import annotations

from modules.legacy_intentions import normaliser


FOLLOWUPS = {
    "continue": "développe davantage",
    "continuer": "développe davantage",
    "vas y": "développe davantage",
    "poursuis": "développe davantage",
    "developpe": "développe davantage",
    "approfondis": "approfondis",
    "plus de details": "donne plus de détails",
    "donne plus de details": "donne plus de détails",
    "detaille": "donne plus de détails",
    "exemples": "donne des exemples",
    "exemple": "donne un exemple",
    "donne des exemples": "donne des exemples",
    "plus d exemples": "donne davantage d'exemples",
    "et aussi": "développe le point complémentaire",
    "des exemples": "donne des exemples",
    "avantages": "explique les avantages",
    "inconvenients": "explique les inconvénients",
    "limites": "explique les limites",
    "applications": "donne les applications pratiques",
    "fonctionnement": "explique le fonctionnement",
    "comment ca marche": "explique le fonctionnement",
}


def contextualiser_suivi(message: str, historique: list[dict]) -> str:
    """Transforme uniquement un suivi court reconnu; sinon renvoie le texte intact."""
    original = str(message).strip()
    key = normaliser(original).strip(" .!?;,:")
    demande = FOLLOWUPS.get(key)
    if demande is None and key.startswith("pourquoi"):
        demande = "explique pourquoi"
    if demande is None:
        return original

    precedent = ""
    for item in reversed(historique or []):
        if isinstance(item, dict) and item.get("role") == "user":
            precedent = str(item.get("content", "")).strip()
            break
    if not precedent or len(precedent) < 4:
        return original
    precedent = precedent[:1000]
    return (
        f"Suivi de la question précédente. La question précédente était : "
        f"{precedent}\nL'utilisateur demande maintenant : {demande}. "
        "Réponds précisément en conservant le sujet et le contexte précédents."
    )
