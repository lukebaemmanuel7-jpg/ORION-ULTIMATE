import json
import os

BASE = os.path.dirname(os.path.abspath(__file__))
CONTEXT_FILE = os.path.join(BASE, "data", "context.json")


def charger_contexte():
    valeur = {
        "sujet": "",
        "derniere_question": "",
        "derniere_reponse": ""
    }

    if not os.path.exists(CONTEXT_FILE):
        return valeur

    try:
        with open(CONTEXT_FILE, "r", encoding="utf-8") as f:
            donnees = json.load(f)

        if isinstance(donnees, dict):
            valeur.update(donnees)

        return valeur

    except (OSError, json.JSONDecodeError):
        return valeur


def sauvegarder_contexte(contexte):
    os.makedirs(os.path.dirname(CONTEXT_FILE), exist_ok=True)

    with open(CONTEXT_FILE, "w", encoding="utf-8") as f:
        json.dump(contexte, f, ensure_ascii=False, indent=4)


def actualiser_contexte(question, reponse):
    contexte = charger_contexte()
    contexte["derniere_question"] = question
    contexte["derniere_reponse"] = reponse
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
