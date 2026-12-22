import json
import os

BASE = os.path.dirname(os.path.abspath(__file__))
CONTEXT_FILE = os.path.join(BASE, "data", "context.json")


def charger_contexte():
    if not os.path.exists(CONTEXT_FILE):
        return {"sujet": "", "derniere_question": "", "derniere_reponse": ""}

    try:
        with open(CONTEXT_FILE, "r", encoding="utf-8") as f:
            return json.load(f)
    except (OSError, json.JSONDecodeError):
        return {"sujet": "", "derniere_question": "", "derniere_reponse": ""}


def sauvegarder_contexte(contexte):
    os.makedirs(os.path.dirname(CONTEXT_FILE), exist_ok=True)

    with open(CONTEXT_FILE, "w", encoding="utf-8") as f:
        json.dump(contexte, f, ensure_ascii=False, indent=4)


def actualiser_contexte(question, reponse):
    contexte = charger_contexte()

    if question:
        contexte["derniere_question"] = question

    if reponse:
        contexte["derniere_reponse"] = reponse

    sauvegarder_contexte(contexte)


def definir_sujet(sujet):
    contexte = charger_contexte()
    contexte["sujet"] = sujet
    sauvegarder_contexte(contexte)


def obtenir_contexte():
    contexte = charger_contexte()

    if not contexte["sujet"]:
        return "Aucun sujet précédent."

    return "Notre dernier sujet était : " + contexte["sujet"]
