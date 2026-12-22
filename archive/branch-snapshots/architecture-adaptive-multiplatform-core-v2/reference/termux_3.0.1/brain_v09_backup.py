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
    obtenir_derniere_conversation,
    obtenir_historique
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


def terminer(message, reponse, rappel=False):
    if not rappel:
        actualiser_contexte(message, reponse)

    return reponse


def repondre(message):
    texte = normaliser(message)

    if not texte:
        return "Je t'écoute."

    # Rappel du sujet précédent
    rappels_sujet = [
        "quel etait notre sujet",
        "quel etait le sujet precedent",
        "de quoi parlions",
        "rappelle moi le sujet",
        "rappelle notre sujet",
        "notre dernier sujet"
    ]

    if any(m in texte for m in rappels_sujet):
        return terminer(message, obtenir_contexte(), True)

    # Rappel de la dernière conversation
    rappels_conversation = [
        "rappelle notre derniere conversation",
        "rappelle notre derniere question",
        "quelle etait ma derniere question",
        "quelle etait ta derniere reponse",
        "derniere conversation"
    ]

    if any(m in texte for m in rappels_conversation):
        return terminer(
            message,
            obtenir_derniere_conversation(),
            True
        )

    # Consultation de l'historique
    if texte in [
        "historique",
        "affiche historique",
        "montre historique",
        "montre nos conversations",
        "historique des conversations"
    ]:
        return terminer(message, obtenir_historique())

    # Recherche Internet
    if texte.startswith("recherche "):
        question = message.strip()[len("recherche "):].strip()

        if not question:
            return terminer(message, "Que dois-je rechercher ?")

        definir_sujet(question)
        resultat = rechercher(question)

        return terminer(message, resultat)

    # Salutations
    if any(x in texte.split() for x in ["bonjour", "salut", "bonsoir"]):
        return terminer(
            message,
            "Bonjour ! Je suis ORION. Comment puis-je vous aider ?"
        )

    # Identité
    if "qui es-tu" in texte or "ton nom" in texte:
        return terminer(
            message,
            "Je suis ORION, ton assistant numérique."
        )

    # Heure et date
    if "heure" in texte:
        return terminer(
            message,
            "Il est " + datetime.now().strftime("%H:%M") + "."
        )

    if "date" in texte:
        return terminer(
            message,
            "Nous sommes le " + datetime.now().strftime("%d/%m/%Y") + "."
        )

    # Mémoire personnelle
    if any(x in texte for x in [
        "que sais-tu de moi",
        "que sais tu de moi",
        "ma memoire",
        "mes souvenirs",
        "souviens-tu"
    ]):
        return terminer(message, afficher_memoire())

    # Enregistrement d'un souvenir
    if texte.startswith("retiens que "):
        souvenir = message.strip()[len("retiens que "):].strip()

        if souvenir:
            return terminer(message, retenir(souvenir))

    # Suppression d'un souvenir
    if texte.startswith("supprime souvenir "):
        try:
            numero = int(texte.split()[-1])
            souvenirs = charger(MEMORY_FILE)

            if numero < 1 or numero > len(souvenirs):
                return terminer(
                    message,
                    "Numéro de souvenir introuvable."
                )

            supprime = souvenirs.pop(numero - 1)
            sauvegarder(MEMORY_FILE, souvenirs)

            return terminer(
                message,
                "Souvenir supprimé : " + supprime["texte"]
            )

        except ValueError:
            return terminer(message, "Indique un numéro valide.")

    # Aide
    if texte in ["aide", "commandes"]:
        aide = (
            "COMMANDES ORION V0.9 :\n"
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
            "- Historique\n"
            "- Quitter"
        )

        return terminer(message, aide)

    # Réponse par défaut
    return terminer(
        message,
        "Je ne connais pas encore la réponse. "
        "Essaie de commencer ta demande par 'Recherche'."
    )


def main():
    print("\n================================")
    print("          ORION V0.9")
    print("    MEMOIRE CONVERSATIONNELLE")
    print("================================")
    print("Mémoire : locale")
    print("Recherche : Internet")
    print("Contexte : activé")
    print("Historique : 6 derniers échanges")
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

        historique.append({
            "utilisateur": message,
            "orion": reponse,
            "date": datetime.now().strftime("%d/%m/%Y %H:%M:%S")
        })

        sauvegarder(HISTORY_FILE, historique)


if __name__ == "__main__":
    main()
