import os
import json
import unicodedata
from datetime import datetime
from internet import rechercher
from context import (
    charger_contexte,
    actualiser_contexte,
    definir_sujet,
    obtenir_contexte,
    obtenir_derniere_conversation
)

BASE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(BASE, "data")
MEMORY_FILE = os.path.join(DATA, "memory.json")
HISTORY_FILE = os.path.join(DATA, "history.json")

os.makedirs(DATA, exist_ok=True)


def charger(fichier):
    if not os.path.exists(fichier):
        return []
    try:
        with open(fichier, "r", encoding="utf-8") as f:
            return json.load(f)
    except (OSError, json.JSONDecodeError):
        return []


def sauvegarder(fichier, donnees):
    with open(fichier, "w", encoding="utf-8") as f:
        json.dump(donnees, f, ensure_ascii=False, indent=4)


def normaliser(texte):
    texte = unicodedata.normalize("NFD", texte.lower().strip())
    return "".join(
        c for c in texte
        if unicodedata.category(c) != "Mn"
    )


def retenir(texte):
    souvenirs = charger(MEMORY_FILE)
    cle = normaliser(texte)

    for souvenir in souvenirs:
        if normaliser(souvenir["texte"]) == cle:
            return "Cette information existe déjà dans ma mémoire."

    souvenirs.append({
        "texte": texte,
        "date": datetime.now().strftime("%d/%m/%Y %H:%M")
    })

    sauvegarder(MEMORY_FILE, souvenirs)
    return "Information enregistrée avec succès."


def afficher_memoire():
    souvenirs = charger(MEMORY_FILE)

    if not souvenirs:
        return "Ma mémoire est encore vide."

    return "Voici ce que je retiens :\n" + "\n".join(
        f"- {s['texte']}" for s in souvenirs
    )


def repondre(message):
    texte = normaliser(message)

    # Rappel du sujet précédent
    rappels_sujet = [
        "quel etait notre sujet",
        "quel etait le sujet precedent",
        "de quoi parlions nous",
        "de quoi parlions-nous",
        "rappelle moi le sujet",
        "rappelle notre sujet",
        "notre dernier sujet"
    ]

    if any(m in texte for m in rappels_sujet):
        return obtenir_contexte()

    # Rappel de la dernière conversation
    rappels_conversation = [
        "rappelle notre derniere conversation",
        "rappelle notre derniere question",
        "quelle etait ma derniere question",
        "quelle etait ta derniere reponse",
        "derniere conversation"
    ]

    if any(m in texte for m in rappels_conversation):
        return obtenir_derniere_conversation()

    # Recherche Internet
    if texte.startswith("recherche "):
        question = message.strip()[len("recherche "):].strip()

        if not question:
            return "Que dois-je rechercher ?"

        definir_sujet(question)
        resultat = rechercher(question)
        actualiser_contexte(message, resultat)
        return resultat

    if any(x in texte for x in ["bonjour", "salut", "bonsoir"]):
        return "Bonjour ! Je suis ORION. Comment puis-je vous aider ?"

    if "qui es-tu" in texte or "ton nom" in texte:
        return "Je suis ORION, ton assistant numérique."

    if "heure" in texte:
        return "Il est " + datetime.now().strftime("%H:%M") + "."

    if "date" in texte:
        return "Nous sommes le " + datetime.now().strftime("%d/%m/%Y") + "."

    if any(x in texte for x in [
        "que sais-tu de moi",
        "que sais tu de moi",
        "ma memoire",
        "mes souvenirs",
        "souviens-tu"
    ]):
        return afficher_memoire()

    if texte.startswith("retiens que "):
        souvenir = message.strip()[len("retiens que "):].strip()
        if souvenir:
            return retenir(souvenir)

    if texte.startswith("supprime souvenir "):
        try:
            numero = int(texte.split()[-1])
            souvenirs = charger(MEMORY_FILE)

            if numero < 1 or numero > len(souvenirs):
                return "Numéro de souvenir introuvable."

            supprime = souvenirs.pop(numero - 1)
            sauvegarder(MEMORY_FILE, souvenirs)
            return "Souvenir supprimé : " + supprime["texte"]

        except ValueError:
            return "Indique un numéro valide."

    if texte in ["aide", "commandes"]:
        return (
            "COMMANDES ORION :\n"
            "- Bonjour\n"
            "- Qui es-tu ?\n"
            "- Quelle heure est-il ?\n"
            "- Quelle est la date ?\n"
            "- Que sais-tu de moi ?\n"
            "- Retiens que ...\n"
            "- Supprime souvenir 2\n"
            "- Recherche ...\n"
            "- Quel était notre sujet ?\n"
            "- Rappelle notre dernière conversation\n"
            "- Quitter"
        )

    return (
        "Je ne connais pas encore la réponse. "
        "Essaie de commencer ta demande par 'Recherche'."
    )


def main():
    print("\n================================")
    print("          ORION V0.7")
    print("    MEMOIRE CONTEXTUELLE")
    print("================================")
    print("Mémoire : locale")
    print("Recherche : Internet")
    print("Contexte : activé")
    print("Tape 'aide' pour les commandes.")
    print("Tape 'quitter' pour arrêter.\n")

    historique = charger(HISTORY_FILE)

    while True:
        message = input("TOI : ").strip()

        if not message:
            continue

        if normaliser(message) in ["quitter", "exit", "stop"]:
            print("ORION : Session terminée.")
            break

        try:
            reponse = repondre(message)
        except Exception as erreur:
            reponse = "Une erreur est survenue : " + str(erreur)

        print("\nORION :", reponse, "\n")

        # Ne pas écraser le contexte lors d'un simple rappel
        texte = normaliser(message)
        rappels = [
            "quel etait notre sujet",
            "quel etait le sujet precedent",
            "de quoi parlions",
            "rappelle moi le sujet",
            "rappelle notre sujet",
            "notre dernier sujet",
            "rappelle notre derniere conversation",
            "rappelle notre derniere question",
            "quelle etait ma derniere question",
            "quelle etait ta derniere reponse",
            "derniere conversation"
        ]

        if not any(m in texte for m in rappels):
            if not texte.startswith("recherche "):
                actualiser_contexte(message, reponse)

        historique.append({
            "utilisateur": message,
            "orion": reponse,
            "date": datetime.now().strftime("%d/%m/%Y %H:%M:%S")
        })

        sauvegarder(HISTORY_FILE, historique)


if __name__ == "__main__":
    main()
