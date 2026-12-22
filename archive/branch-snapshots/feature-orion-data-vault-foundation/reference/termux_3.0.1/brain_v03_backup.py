import os
import json
from datetime import datetime

BASE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(BASE, "data")
MEMORY_FILE = os.path.join(DATA, "memory.json")
HISTORY_FILE = os.path.join(DATA, "history.json")

os.makedirs(DATA, exist_ok=True)


def load_json(path):
    if not os.path.exists(path):
        return []
    try:
        with open(path, "r", encoding="utf-8") as f:
            return json.load(f)
    except (OSError, json.JSONDecodeError):
        return []


def save_json(path, data):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=4)


def remember(text):
    memories = load_json(MEMORY_FILE)
    memories.append({
        "texte": text,
        "date": datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    })
    save_json(MEMORY_FILE, memories)


def answer(message):
    text = message.lower().strip()

    if any(x in text for x in ["bonjour", "salut", "bonsoir"]):
        return "Bonjour ! Je suis ORION. Comment puis-je vous aider ?"

    if "ton nom" in text or "qui es-tu" in text:
        return "Je suis ORION, ton assistant numérique."

    if "heure" in text:
        return "Heure actuelle : " + datetime.now().strftime("%H:%M")

    if "date" in text:
        return "Nous sommes le " + datetime.now().strftime("%d/%m/%Y")

    if any(x in text for x in [
        "ma mémoire",
        "souviens-tu",
        "sais-tu de moi",
        "sais tu de moi",
        "que sais-tu de moi"
    ]):
        memories = load_json(MEMORY_FILE)

        if not memories:
            return "Ma mémoire est encore vide."

        return "Voici ce que je retiens :\n" + "\n".join(
            "- " + item["texte"] for item in memories
        )

    if text.startswith("retiens que "):
        souvenir = message[len("retiens que "):].strip()

        if souvenir:
            remember(souvenir)
            return "Information enregistrée dans ma mémoire."

        return "Quelle information dois-je retenir ?"

    if "aide" in text:
        return (
            "Commandes disponibles :\n"
            "- Bonjour\n"
            "- Qui es-tu ?\n"
            "- Quelle heure est-il ?\n"
            "- Quelle est la date ?\n"
            "- Que sais-tu de moi ?\n"
            "- Retiens que ...\n"
            "- Quitter"
        )

    return (
        "Je n'ai pas encore appris à répondre à cette question. "
        "Mon intelligence locale sera améliorée progressivement."
    )


def main():
    print("\n================================")
    print("       ORION V0.3")
    print("   CERVEAU CONVERSATIONNEL")
    print("================================")
    print("Système : Hors ligne")
    print("Tape 'aide' pour découvrir mes commandes.")
    print("Tape 'quitter' pour arrêter.\n")

    history = load_json(HISTORY_FILE)

    while True:
        message = input("TOI : ").strip()

        if not message:
            continue

        if message.lower() in ["quitter", "exit", "stop"]:
            print("ORION : Session terminée.")
            break

        response = answer(message)
        print("\nORION :", response, "\n")

        history.append({
            "utilisateur": message,
            "orion": response,
            "date": datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        })

        save_json(HISTORY_FILE, history)


if __name__ == "__main__":
    main()
