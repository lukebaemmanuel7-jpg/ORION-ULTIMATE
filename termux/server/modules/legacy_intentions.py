"""Compréhension déterministe des intentions héritée d'ORION 3.0.

Le module ne déclenche aucune action sensible. Il classe les formulations
et extrait les paramètres pour que le CORE décide ensuite quoi faire.
"""
from __future__ import annotations

import re
import unicodedata


def normaliser(texte: str) -> str:
    texte = unicodedata.normalize("NFD", str(texte).lower().strip())
    texte = "".join(c for c in texte if unicodedata.category(c) != "Mn")
    texte = texte.replace("'", " ")
    texte = re.sub(r"[^a-z0-9\s|]", " ", texte)
    return " ".join(texte.split())


REGLES = {
    "salutation": ("bonjour", "salut", "bonsoir", "coucou", "salut orion", "bonjour orion"),
    "heure": ("quelle heure est il", "donne moi l heure", "tu peux me donner l heure",
              "peux tu me donner l heure", "il est quelle heure", "indique moi l heure",
              "affiche l heure", "dis moi l heure"),
    "date": ("quelle est la date", "quelle date sommes nous", "donne moi la date",
             "on est quel jour", "quel jour sommes nous"),
    "identite": ("qui es tu", "quel est ton nom", "comment tu t appelles", "presente toi"),
    "historique": ("historique", "affiche historique", "montre historique",
                   "montre nos conversations", "historique des conversations"),
    "memoire": ("que sais tu de moi", "que sais tu sur moi", "quels sont mes souvenirs",
                "montre ma memoire", "affiche ma memoire"),
    "rappel_sujet": ("quel etait notre sujet", "quel etait le sujet precedent",
                     "de quoi parlions nous", "rappelle moi notre sujet"),
    "rappel_conversation": ("rappelle notre derniere conversation",
                            "quelle etait ma derniere question",
                            "quelle etait ta derniere reponse",
                            "rappelle notre derniere question"),
    "aide": ("aide", "aide moi", "quelles sont tes commandes", "montre tes commandes"),
}

PREFIXES = {
    "documents": ("cherche dans mes documents", "recherche dans mes documents",
                  "trouve dans mes documents", "documents"),
    "recherche_web": ("cherche sur internet", "recherche sur internet",
                      "cherche sur le web", "recherche sur le web"),
    "recherche_sources": ("cherche des sources", "recherche des sources",
                          "trouve des sources", "sources"),
    "connaissances_recherche": ("cherche dans mes connaissances",
                                "recherche dans mes connaissances", "connaissances"),
    "retenir": ("retiens que", "souviens toi que", "memorise que",
                "garde en memoire que"),
    "apprendre": ("apprends que", "apprend que"),
    "supprimer_souvenir": ("supprime souvenir", "efface souvenir"),
}


def _extraire(texte: str, prefixes: tuple[str, ...]):
    for prefixe in sorted(prefixes, key=len, reverse=True):
        if texte == prefixe:
            return ""
        if texte.startswith(prefixe + " "):
            return texte[len(prefixe):].strip()
    return None


def comprendre(message: str) -> dict:
    texte = normaliser(message)
    resultat = {
        "intention": "inconnu",
        "confiance": 0.0,
        "texte_original": str(message),
        "texte_normalise": texte,
        "parametres": {},
        "clarification": False,
    }
    if not texte:
        resultat["clarification"] = True
        return resultat

    for intention, prefixes in PREFIXES.items():
        contenu = _extraire(texte, prefixes)
        if contenu is None:
            continue
        resultat["intention"] = intention
        resultat["confiance"] = 0.98
        resultat["parametres"]["contenu"] = contenu
        if intention == "apprendre":
            parties = [part.strip() for part in contenu.split("|")]
            resultat["parametres"]["parties"] = parties
            if len(parties) < 3 or not all(parties[:3]):
                resultat["clarification"] = True
            else:
                resultat["parametres"].update({
                    "domaine": parties[0], "sujet": parties[1],
                    "information": parties[2],
                })
                if len(parties) > 3:
                    resultat["parametres"]["source"] = parties[3]
        elif not contenu:
            resultat["clarification"] = True
        return resultat

    for intention, exemples in REGLES.items():
        if texte in exemples:
            resultat["intention"] = intention
            resultat["confiance"] = 0.99
            return resultat

    # Ne jamais avaler une vraie question qui commence par une salutation.
    mots = texte.split()
    if mots[0] in {"bonjour", "salut", "bonsoir", "coucou"} and len(mots) <= 3:
        resultat["intention"] = "salutation"
        resultat["confiance"] = 0.90
    elif "heure" in mots and any(m in mots for m in ("donne", "indique", "affiche", "quelle", "dis")):
        resultat["intention"] = "heure"
        resultat["confiance"] = 0.80
    elif "date" in mots and any(m in mots for m in ("donne", "indique", "quelle", "affiche")):
        resultat["intention"] = "date"
        resultat["confiance"] = 0.80
    return resultat
