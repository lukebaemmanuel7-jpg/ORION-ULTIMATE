import os
import json
import unicodedata
from datetime import datetime

from modules.conversation.dialogue import GestionDialogue
from modules.memory_core.integration import (
    retenir_personnel,
    afficher_memoire_personnelle,
    rechercher_memoire,
    memoriser_conversation,
    supprimer_memoire,
    obtenir_souvenir
)

from internet import rechercher
from recherche_sources import rechercher_documentation
from modules.documents.reponse_documentaire import repondre as repondre_documentaire

from modules.knowledge import (
    ajouter,
    rechercher as rechercher_connaissance,
    afficher_tout,
    statistiques
)

from context import (
    actualiser_contexte,
    definir_sujet,
    obtenir_contexte,
    obtenir_derniere_conversation,
    obtenir_historique
)

dialogue_orion = GestionDialogue()
suppression_en_attente = None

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
    return retenir_personnel(texte)


def afficher_memoire():
    return afficher_memoire_personnelle()


def afficher_connaissances(resultats):
    if not resultats:
        return "Je n'ai trouvé aucune connaissance dans ma base."

    lignes = ["Voici les connaissances retrouvées :"]

    for element in resultats:
        lignes.append(
            f"\nID : {element['id']}"
            f"\nDomaine : {element['domaine']}"
            f"\nSujet : {element['sujet']}"
            f"\nInformation : {element['contenu']}"
            f"\nSource : {element['source'] or 'Non renseignée'}"
        )

    return "\n".join(lignes)


def terminer(message, reponse, rappel=False):
    if not rappel:
        actualiser_contexte(message, reponse)

    return reponse


def repondre(message):
    global suppression_en_attente

    texte = normaliser(message)

    if not texte:
        return "Je t'écoute."

    # Confirmation indépendante des suppressions.
    if suppression_en_attente is not None:
        identifiant = suppression_en_attente

        if texte in ("confirmer", "confirme", "oui"):
            resultat = supprimer_memoire(identifiant, confirmer=True)
            suppression_en_attente = None

            if resultat.get("statut") == "OK":
                return terminer(
                    message,
                    f"Souvenir ID {identifiant} supprimé de la mémoire active."
                )

            return terminer(
                message,
                f"La suppression a échoué : {resultat.get('statut', 'ERREUR')}."
            )

        if texte in ("annuler", "annule", "non"):
            suppression_en_attente = None
            return terminer(message, "Suppression annulée. Le souvenir est conservé.")

        return terminer(
            message,
            "Une suppression est en attente. Réponds « Confirmer » ou « Annuler »."
        )


    # Gestion des demandes conversationnelles en attente.
    if dialogue_orion.demande_en_attente is not None:
        if texte in ["annule", "annuler", "annule la demande"]:
            dialogue_orion.annuler()
            return terminer(message, "La demande en attente a été annulée.")

        resultat_dialogue = dialogue_orion.repondre(message)

        if resultat_dialogue["statut"] == "CLARIFICATION":
            return terminer(message, resultat_dialogue["question"])

        if resultat_dialogue["statut"] == "TERMINE":
            parametres = resultat_dialogue["analyse"]["parametres"]

            resultat = ajouter(
                parametres["domaine"],
                parametres["sujet"],
                parametres["information"],
                parametres.get("source", "")
            )
            return terminer(message, resultat)

        return terminer(
            message,
            resultat_dialogue.get(
                "message",
                "Je n'ai pas pu compléter cette demande."
            )
        )

    # Début d'une demande d'apprentissage conversationnelle.
    if texte.startswith("apprends que "):
        resultat_dialogue = dialogue_orion.commencer(message)

        if resultat_dialogue["statut"] == "CLARIFICATION":
            return terminer(message, resultat_dialogue["question"])

        if resultat_dialogue["statut"] == "TERMINE":
            parametres = resultat_dialogue["analyse"]["parametres"]

            resultat = ajouter(
                parametres["domaine"],
                parametres["sujet"],
                parametres["information"],
                parametres.get("source", "")
            )
            return terminer(message, resultat)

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

    # Historique
    if texte in [
        "historique",
        "affiche historique",
        "montre historique",
        "montre nos conversations",
        "historique des conversations"
    ]:
        return terminer(message, obtenir_historique())

    # Rechercher une connaissance
    if texte.startswith("connaissances "):
        mot_cle = message.strip()[len("connaissances "):].strip()

        if not mot_cle:
            return terminer(message, "Quel sujet dois-je rechercher ?")

        resultats = rechercher_connaissance(mot_cle)
        return terminer(message, afficher_connaissances(resultats))

    # Afficher toutes les connaissances
    if texte in [
        "montre mes connaissances",
        "affiche mes connaissances",
        "toutes les connaissances"
    ]:
        return terminer(
            message,
            afficher_connaissances(afficher_tout())
        )

    # Statistiques de la base
    if texte in [
        "statistiques connaissances",
        "statistiques de la base",
        "etat de ma base de connaissances"
    ]:
        infos = statistiques()

        reponse = (
            "ÉTAT DE LA BASE DE CONNAISSANCES\n"
            f"Nombre de connaissances : {infos['connaissances']}\n"
            f"Nombre de domaines : {infos['domaines']}\n"
            f"Base locale : {infos['base']}"
        )

        return terminer(message, reponse)

    # Recherche des sources documentaires
    if texte.startswith("sources "):
        question = message.strip()[len("sources "):].strip()

        if not question:
            return terminer(message, "Quelles sources dois-je rechercher ?")

        definir_sujet(question)
        resultat = rechercher_documentation(question)
        return terminer(message, resultat)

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

    # Enregistrement d'un souvenir personnel
    if texte.startswith("retiens que "):
        souvenir = message.strip()[len("retiens que "):].strip()

        if souvenir:
            return terminer(message, retenir(souvenir))

    # Demande de suppression sécurisée par identifiant SQLite.
    if texte.startswith("supprime souvenir "):
        try:
            identifiant = int(texte.split()[-1])
        except ValueError:
            return terminer(message, "Indique un identifiant numérique valide.")

        souvenir = obtenir_souvenir(identifiant)

        if not souvenir:
            return terminer(message, "Souvenir introuvable.")

        suppression_en_attente = identifiant

        return terminer(
            message,
            "Confirmation nécessaire pour supprimer ce souvenir :\n"
            f"ID : {identifiant}\n"
            f"Sujet : {souvenir.get('sujet', '')}\n"
            f"Contenu : {souvenir.get('contenu', '')}\n\n"
            "Réponds « Confirmer » ou « Annuler »."
        )

    # Recherche dans les documents locaux
    if texte == "documents":
        return terminer(
            message,
            "Précise le sujet à rechercher. Exemple : Documents fibre optique."
        )

    if texte.startswith("documents "):
        question = message.strip()[len("documents "):].strip()

        if not question:
            return terminer(
                message,
                "Précise le sujet à rechercher dans mes documents."
            )

        definir_sujet(question)

        try:
            resultat = repondre_documentaire(question)
        except Exception as erreur:
            resultat = (
                "Une erreur est survenue pendant la recherche documentaire : "
                + str(erreur)
            )

        return terminer(message, resultat)

    # Aide
    if texte in ["aide", "commandes"]:
        aide = (
            "COMMANDES ORION :\n"
            "- Bonjour\n"
            "- Qui es-tu ?\n"
            "- Quelle heure est-il ?\n"
            "- Quelle est la date ?\n"
            "- Que sais-tu de moi ?\n"
            "- Retiens que ...\n"
            "- Supprime souvenir 2\n"
            "- Apprends que domaine | sujet | information\n"
            "- Connaissances fibre\n"
            "- Montre mes connaissances\n"
            "- Statistiques connaissances\n"
            "- Recherche ...\n"
            "- Sources ...\n"
            "- Documents ...\n"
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
        "Essaie une commande ou commence ta demande par 'Recherche'."
    )


def main():
    print("\n================================")
    print("          ORION V1.0")
    print("    BASE DE CONNAISSANCES")
    print("================================")
    print("Mémoire personnelle : locale")
    print("Base de connaissances : SQLite")
    print("Recherche : Internet")
    print("Contexte : activé")
    print("Historique : activé")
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
