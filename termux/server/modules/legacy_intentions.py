"""Intentions conversationnelles héritées d'ORION 3.0, adaptées au CORE actuel.

Ce module classe uniquement la demande. Il n'exécute aucune action externe.
Les commandes à effet restent soumises aux routes sécurisées et confirmations ORION.
"""
from __future__ import annotations

import re
import unicodedata


def normaliser(texte: str) -> str:
    texte = unicodedata.normalize("NFD", str(texte).lower().strip())
    texte = "".join(c for c in texte if unicodedata.category(c) != "Mn")
    texte = texte.replace("'", " ")
    texte = re.sub(r"[^a-z0-9\\s|]", " ", texte)
    return " ".join(texte.split())


REGLES = {
    "salutation": {"bonjour", "salut", "bonsoir", "coucou", "bonjour orion", "salut orion"},
    "heure": {
        "quelle heure est il", "donne moi l heure", "tu peux me donner l heure",
        "peux tu me donner l heure", "il est quelle heure", "indique moi l heure",
        "affiche l heure", "dis moi l heure",
    },
    "date": {
        "quelle est la date", "quelle date sommes nous", "donne moi la date",
        "on est quel jour", "quel jour sommes nous",
    },
    "identite": {"qui es tu", "quel est ton nom", "comment tu t appelles", "presente toi"},
    "historique": {
        "historique", "affiche historique", "montre historique",
        "montre nos conversations", "historique des conversations",
    },
    "memoire": {
        "que sais tu de moi", "que sais tu sur moi", "quels sont mes souvenirs",
        "montre ma memoire", "affiche ma memoire",
    },
    "rappel_sujet": {
        "quel etait notre sujet", "quel etait le sujet precedent",
        "de quoi parlions nous", "rappelle moi notre sujet",
    },
    "rappel_conversation": {
        "rappelle notre derniere conversation", "quelle etait ma derniere question",
        "quelle etait ta derniere reponse", "rappelle notre derniere question",
    },
    "aide": {"aide", "aide moi", "quelles sont tes commandes", "montre tes commandes"},
    "connaissances_toutes": {
        "montre mes connaissances", "affiche mes connaissances", "toutes les connaissances",
    },
    "connaissances_stats": {
        "statistiques connaissances", "statistiques de la base",
        "etat de ma base de connaissances",
    },
}

PREFIXES = {
    "documents": (
        "cherche dans mes documents", "recherche dans mes documents",
        "trouve dans mes documents", "documents",
    ),
    "recherche_web": (
        "cherche sur internet", "recherche sur internet",
        "cherche sur le web", "recherche sur le web",
    ),
    "recherche_sources": ("cherche des sources", "recherche des sources", "trouve des sources", "sources"),
    "connaissances_recherche": (
        "cherche dans mes connaissances", "recherche dans mes connaissances", "connaissances",
    ),
    "retenir": ("retiens que", "souviens toi que", "memorise que", "garde en memoire que"),
    "apprendre": ("apprends que", "apprend que"),
}


def comprendre(message: str) -> dict:
    texte = normaliser(message)
    result = {
        "intention": "inconnu",
        "confiance": 0.0,
        "texte_original": str(message),
        "texte_normalise": texte,
        "parametres": {},
    }
    if not texte:
        return result

    for intention, expressions in REGLES.items():
        if texte in expressions:
            result["intention"] = intention
            result["confiance"] = 0.99
            return result

    # Les commandes à préfixe sont reconnues seulement si elles sont explicites.
    for intention, prefixes in PREFIXES.items():
        for prefix in sorted(prefixes, key=len, reverse=True):
            if texte == prefix or texte.startswith(prefix + " "):
                contenu = texte[len(prefix):].strip()
                result["intention"] = intention
                result["confiance"] = 0.98
                result["parametres"]["contenu"] = contenu
                if intention == "apprendre":
                    result["parametres"]["parties"] = [p.strip() for p in contenu.split("|")]
                return result

    # Ne jamais transformer une vraie question commençant par Bonjour/Salut
    # en simple salutation : "Bonjour, explique-moi..." doit aller à Qwen.
    mots = texte.split()
    if len(mots) <= 3 and mots and mots[0] in {"bonjour", "salut", "bonsoir", "coucou"}:
        result["intention"] = "salutation"
        result["confiance"] = 0.90
        return result

    if "heure" in mots and any(m in mots for m in {"donne", "indique", "affiche", "quelle", "dis"}):
        result["intention"] = "heure"
        result["confiance"] = 0.80
    elif "date" in mots and any(m in mots for m in {"donne", "indique", "quelle", "affiche"}):
        result["intention"] = "date"
        result["confiance"] = 0.80
    return result
