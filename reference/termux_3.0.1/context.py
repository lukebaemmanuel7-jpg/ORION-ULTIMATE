import json
import os
from modules.security_gateway.secure_storage import read_json as lire_json_securise, write_json as ecrire_json_securise

BASE = os.path.dirname(os.path.abspath(__file__))
CONTEXT_FILE = os.path.join(BASE, "data", "context.json")
MAX_ECHANGES = 6


def charger_contexte():
    valeur = {
        "sujet": "",
        "derniere_question": "",
        "derniere_reponse": "",
        "historique": []
    }

    if not os.path.exists(CONTEXT_FILE):
        return valeur

    try:
        donnees = lire_json_securise(CONTEXT_FILE, valeur, "data/context.json")
        if isinstance(donnees, dict):
            valeur.update(donnees)

        if not isinstance(valeur.get("historique"), list):
            valeur["historique"] = []

        return valeur

    except (OSError, json.JSONDecodeError):
        return valeur


def sauvegarder_contexte(contexte):
    os.makedirs(os.path.dirname(CONTEXT_FILE), exist_ok=True)

    ecrire_json_securise(CONTEXT_FILE, contexte, "data/context.json")


def actualiser_contexte(question, reponse):
    contexte = charger_contexte()

    contexte["derniere_question"] = question
    contexte["derniere_reponse"] = reponse

    historique = contexte.get("historique", [])
    historique.append({
        "question": question,
        "reponse": reponse
    })

    contexte["historique"] = historique[-MAX_ECHANGES:]

    sauvegarder_contexte(contexte)


def definir_sujet(sujet):
    contexte = charger_contexte()
    contexte["sujet"] = sujet
    sauvegarder_contexte(contexte)


def obtenir_contexte():
    contexte = charger_contexte()
    sujet = contexte.get("sujet", "")

    if not sujet:
        return "Je n'ai pas encore enregistré de sujet."

    return "Notre dernier sujet était : " + sujet


def obtenir_derniere_conversation():
    contexte = charger_contexte()

    question = contexte.get("derniere_question", "")
    reponse = contexte.get("derniere_reponse", "")

    return (
        "Dernière question : " + (question or "Aucune")
        + "\nDernière réponse : " + (reponse or "Aucune")
    )


def obtenir_historique():
    contexte = charger_contexte()
    historique = contexte.get("historique", [])

    if not historique:
        return "Aucun échange enregistré."

    lignes = []

    for numero, echange in enumerate(historique, start=1):
        lignes.append(
            f"{numero}. Toi : {echange.get('question', '')}\n"
            f"   ORION : {echange.get('reponse', '')}"
        )

    return "\n".join(lignes)
