import re
import unicodedata


def normaliser(texte):
    """Normalise le texte sans supprimer les séparateurs utiles."""

    texte = str(texte).lower().strip()
    texte = unicodedata.normalize("NFD", texte)

    texte = "".join(
        c for c in texte
        if unicodedata.category(c) != "Mn"
    )

    texte = texte.replace("'", " ")
    texte = re.sub(r"[^a-z0-9\s|]", " ", texte)

    return " ".join(texte.split())


REGLES = {
    "salutation": [
        "bonjour", "salut", "bonsoir", "coucou",
        "salut orion", "bonjour orion"
    ],

    "heure": [
        "quelle heure est il",
        "donne moi l heure",
        "tu peux me donner l heure",
        "peux tu me donner l heure",
        "il est quelle heure",
        "indique moi l heure",
        "affiche l heure",
        "dis moi l heure"
    ],

    "date": [
        "quelle est la date",
        "quelle date sommes nous",
        "donne moi la date",
        "on est quel jour",
        "quel jour sommes nous"
    ],

    "identite": [
        "qui es tu",
        "quel est ton nom",
        "comment tu t appelles",
        "presente toi"
    ],

    "historique": [
        "historique",
        "affiche historique",
        "montre historique",
        "montre nos conversations",
        "historique des conversations"
    ],

    "memoire": [
        "que sais tu de moi",
        "que sais tu sur moi",
        "quels sont mes souvenirs",
        "montre ma memoire",
        "affiche ma memoire"
    ],

    "rappel_sujet": [
        "quel etait notre sujet",
        "quel etait le sujet precedent",
        "de quoi parlions nous",
        "rappelle moi notre sujet"
    ],

    "rappel_conversation": [
        "rappelle notre derniere conversation",
        "quelle etait ma derniere question",
        "quelle etait ta derniere reponse",
        "rappelle notre derniere question"
    ],

    "aide": [
        "aide",
        "aide moi",
        "quelles sont tes commandes",
        "montre tes commandes"
    ],

    "connaissances_toutes": [
        "montre mes connaissances",
        "affiche mes connaissances",
        "toutes les connaissances"
    ],

    "connaissances_stats": [
        "statistiques connaissances",
        "statistiques de la base",
        "etat de ma base de connaissances"
    ]
}


PREFIXES = {
    "documents": [
        "cherche dans mes documents",
        "recherche dans mes documents",
        "trouve dans mes documents",
        "documents"
    ],

    "recherche_web": [
        "cherche sur internet",
        "recherche sur internet",
        "cherche sur le web",
        "recherche sur le web",
        "recherche"
    ],

    "recherche_sources": [
        "cherche des sources",
        "recherche des sources",
        "trouve des sources",
        "sources"
    ],

    "connaissances_recherche": [
        "cherche dans mes connaissances",
        "recherche dans mes connaissances",
        "connaissances"
    ],

    "retenir": [
        "retiens que",
        "souviens toi que",
        "memorise que",
        "garde en memoire que"
    ],

    "apprendre": [
        "apprends que",
        "apprend que"
    ],

    "supprimer_souvenir": [
        "supprime souvenir",
        "efface souvenir"
    ]
}


def extraire_apres_prefixe(texte, prefixes):
    for prefixe in sorted(prefixes, key=len, reverse=True):
        if texte == prefixe:
            return ""

        if texte.startswith(prefixe + " "):
            return texte[len(prefixe):].strip()

    return None


def comprendre(message):
    texte = normaliser(message)

    resultat = {
        "intention": "inconnu",
        "confiance": 0.0,
        "texte_original": str(message),
        "texte_normalise": texte,
        "parametres": {},
        "clarification": False
    }

    if not texte:
        resultat["clarification"] = True
        return resultat

    # Commandes avec contenu variable
    for intention, prefixes in PREFIXES.items():
        contenu = extraire_apres_prefixe(texte, prefixes)

        if contenu is not None:
            resultat["intention"] = intention
            resultat["confiance"] = 0.98

            if intention == "apprendre":
                parties = [
                    partie.strip()
                    for partie in contenu.split("|")
                ]

                resultat["parametres"]["parties"] = parties

                if len(parties) < 3 or not all(parties[:3]):
                    resultat["clarification"] = True
                else:
                    resultat["parametres"]["domaine"] = parties[0]
                    resultat["parametres"]["sujet"] = parties[1]
                    resultat["parametres"]["information"] = parties[2]

                    if len(parties) >= 4:
                        resultat["parametres"]["source"] = parties[3]

            else:
                resultat["parametres"]["contenu"] = contenu

                if not contenu:
                    resultat["clarification"] = True

            return resultat

    # Expressions connues
    for intention, exemples in REGLES.items():
        for exemple in exemples:
            if texte == normaliser(exemple):
                resultat["intention"] = intention
                resultat["confiance"] = 0.99
                return resultat

    # Salutations accompagnées d'autres mots
    premier_mot = texte.split()[0]

    if premier_mot in ["bonjour", "salut", "bonsoir", "coucou"]:
        resultat["intention"] = "salutation"
        resultat["confiance"] = 0.90
        return resultat

    # Reconnaissance de formulations supplémentaires
    if "heure" in texte and any(
        mot in texte.split()
        for mot in ["donne", "indique", "affiche", "quelle", "dis"]
    ):
        resultat["intention"] = "heure"
        resultat["confiance"] = 0.80
        return resultat

    if "date" in texte and any(
        mot in texte.split()
        for mot in ["donne", "indique", "quelle", "affiche"]
    ):
        resultat["intention"] = "date"
        resultat["confiance"] = 0.80
        return resultat

    return resultat
