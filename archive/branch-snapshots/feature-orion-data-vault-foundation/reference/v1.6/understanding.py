import unicodedata
import re


def normaliser(texte):
    texte = unicodedata.normalize("NFD", texte.lower().strip())

    texte = "".join(
        c for c in texte
        if unicodedata.category(c) != "Mn"
    )

    texte = re.sub(r"[^a-z0-9\s]", " ", texte)
    return " ".join(texte.split())


INTENTIONS = {
    "salutation": [
        "bonjour",
        "salut",
        "bonsoir",
        "coucou",
        "bonne journee",
        "bonjour orion",
        "salut orion",
        "bonsoir orion"
    ],

    "heure": [
        "quelle heure est il",
        "donne moi l heure",
        "il est quelle heure",
        "indique moi l heure",
        "affiche l heure",
        "peux tu me donner l heure",
        "dis moi l heure"
    ],

    "date": [
        "quelle est la date",
        "quelle date sommes nous",
        "donne moi la date",
        "on est quel jour",
        "indique la date",
        "quelle est la date aujourd hui",
        "nous sommes quel jour"
    ],

    "identite": [
        "qui es tu",
        "quel est ton nom",
        "comment tu t appelles",
        "presente toi",
        "quel est ton prenom"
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
        "quels sont mes souvenirs",
        "affiche ma memoire",
        "montre ma memoire"
    ],

    "rappel_sujet": [
        "quel etait notre sujet",
        "quel etait le sujet precedent",
        "de quoi parlions nous",
        "rappelle moi le sujet"
    ],

    "rappel_conversation": [
        "rappelle notre derniere conversation",
        "quelle etait ma derniere question",
        "quelle etait ta derniere reponse",
        "rappelle notre derniere question"
    ]
}


def comprendre(message):
    texte = normaliser(message)

    if not texte:
        return "inconnu"

    for intention, exemples in INTENTIONS.items():
        for exemple in exemples:
            if texte == normaliser(exemple):
                return intention

    # Reconnaissance des salutations avec un nom ajouté
    premier_mot = texte.split()[0]

    if premier_mot in ["bonjour", "salut", "bonsoir", "coucou"]:
        return "salutation"

    return "inconnu"


if __name__ == "__main__":
    tests = [
        "Bonjour ORION",
        "Donne-moi l'heure",
        "Il est quelle heure ?",
        "Quelle date sommes-nous ?",
        "Comment tu t'appelles ?",
        "Montre ma mémoire",
        "Montre nos conversations"
    ]

    for phrase in tests:
        print(f"{phrase} => {comprendre(phrase)}")
