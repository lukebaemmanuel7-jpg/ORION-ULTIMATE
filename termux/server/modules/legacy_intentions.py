"""Détection légère d'intentions issue du moteur conversationnel ORION 3.0.

Ce module est volontairement sans dépendance et ne remplace pas le moteur Qwen.
Il sert uniquement à router quelques commandes locales non ambiguës.
"""
from __future__ import annotations

import re
import unicodedata


def normaliser(texte: str) -> str:
    texte = unicodedata.normalize("NFD", str(texte).lower().strip())
    texte = "".join(c for c in texte if unicodedata.category(c) != "Mn")
    texte = texte.replace("'", " ")
    return " ".join(re.sub(r"[^a-z0-9\s|]", " ", texte).split())


REGLES = {
    "salutation": ("bonjour", "salut", "bonsoir", "coucou", "bonjour orion", "salut orion"),
    "heure": (
        "quelle heure est il", "donne moi l heure", "tu peux me donner l heure",
        "peux tu me donner l heure", "il est quelle heure", "indique moi l heure",
        "affiche l heure", "dis moi l heure",
    ),
    "date": (
        "quelle est la date", "quelle date sommes nous", "donne moi la date",
        "on est quel jour", "quel jour sommes nous",
    ),
    "identite": (
        "qui es tu", "quel est ton nom", "comment tu t appelles", "presente toi",
    ),
    "aide": ("aide", "aide moi", "quelles sont tes commandes", "montre tes commandes"),
}


def comprendre(message: str) -> dict:
    texte = normaliser(message)
    result = {"intention": "inconnu", "texte_normalise": texte, "parametres": {}}
    if not texte:
        return result

    for intention, expressions in REGLES.items():
        if texte in expressions:
            result["intention"] = intention
            return result

    # Une salutation suivie d'une vraie question ne doit pas interrompre la question.
    premier = texte.split()[0]
    if premier in {"bonjour", "salut", "bonsoir", "coucou"} and len(texte.split()) <= 3:
        result["intention"] = "salutation"
    return result
