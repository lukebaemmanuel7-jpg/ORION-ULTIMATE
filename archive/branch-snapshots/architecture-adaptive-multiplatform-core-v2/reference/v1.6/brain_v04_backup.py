import os
import json
import unicodedata
from datetime import datetime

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
    texte = texte.lower().strip()
    texte = unicodedata.normalize("NFD", texte)
    return "".join(
        c for c in texte
        if unicodedata.category(c) != "Mn"
    )


def afficher_memoire():
    souvenirs = charger(MEMORY_FILE)

    if not souvenirs:
        print("ORION : Ma mémoire est vide.")
        return

    print("\n===== MA MÉMOIRE =====")

    for i, souvenir in enumerate(souvenirs, 1):
        print(f"{i}. {souvenir['texte']}")
        print(f"   Date : {souvenir.get('date', 'Inconnue')}")


def retenir(texte):
    souvenirs = charger(MEMORY_FILE)
    cle = normaliser(texte)

    for souvenir in souvenirs:
        if normaliser(souvenir["texte"]) == cle:
            print("ORION : Cette information existe déjà dans ma mémoire.")
            return

    souvenirs.append({
        "texte": texte,
        "date": datetime.now().strftime("%d/%m/%Y %H:%M")
    })

    sauvegarder(MEMORY_FILE, souvenirs)
    print("ORION : Information enregistrée avec succès.")


def supprimer_souvenir(numero):
    souvenirs = charger(MEMORY_FILE)

    if numero < 1 or numero > len(souvenirs):
        print("ORION : Numéro de souvenir introuvable.")
        return

    supprime = souvenirs.pop(numero - 1)
    sauvegarder(MEMORY_FILE, souvenirs)

    print("ORION : Souvenir supprimé :", supprime["texte"])


def repondre(message):
    texte = normaliser(message)

    if any(x in texte for x in ["bonjour", "salut", "bonsoir"]):
        return "Bonjour ! Je suis ORION, votre assistant numérique."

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
        "souviens-tu",
        "souviens tu",
        "mes souvenirs"
    ]):
        souvenirs = charger(MEMORY_FILE)

        if not souvenirs:
            return "Ma mémoire est encore vide."

        return "Voici ce que je retiens :\n" + "\n".join(
            "- " + s["texte"] for s in souvenirs
        )

    if texte.startswith("retiens que "):
        souvenir = message.strip()[len("retiens que "):].strip()

        if souvenir:
            retenir(souvenir)
            return "Je viens de traiter ta demande."

    if texte.startswith("supprime souvenir "):
        try:
            numero = int(texte.split()[-1])
            supprimer_souvenir(numero)
            return "Demande de suppression traitée."
        except ValueError:
            return "Indique un numéro valide."

    if texte in ["aide", "commandes"]:
        return (
            "COMMANDES DISPONIBLES :\n"
            "Bonjour\n"
            "Qui es-tu ?\n"
            "Quelle heure est-il ?\n"
            "Quelle est la date ?\n"
            "Que sais-tu de moi ?\n"
            "Retiens que ...\n"
            "Supprime souvenir 2\n"
            "Quitter"
        )

    return (
        "Je n'ai pas encore appris à répondre à cette question. "
        "Mon intelligence sera améliorée progressivement."
    )


def main():
    print("\n================================")
    print("          ORION V0.4")
    print("       MÉMOIRE INTELLIGENTE")
    print("================================")
    print("Mode : Hors ligne")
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

        reponse = repondre(message)
        print("\nORION :", reponse, "\n")

        historique.append({
            "utilisateur": message,
            "orion": reponse,
            "date": datetime.now().strftime("%d/%m/%Y %H:%M:%S")
        })

        sauvegarder(HISTORY_FILE, historique)


if __name__ == "__main__":
    main()
