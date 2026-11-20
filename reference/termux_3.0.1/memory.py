import json
import os
from datetime import datetime
from modules.security_gateway.secure_storage import read_json as lire_json_securise, write_json as ecrire_json_securise

DOSSIER = os.path.dirname(os.path.abspath(__file__))
FICHIER = os.path.join(DOSSIER, "data", "memory.json")

os.makedirs(os.path.dirname(FICHIER), exist_ok=True)


def charger_memoire():
    if not os.path.exists(FICHIER):
        return []

    return lire_json_securise(FICHIER, [], "data/memory.json")


def sauvegarder_memoire(memoire):
    ecrire_json_securise(FICHIER, memoire, "data/memory.json")


def ajouter_souvenir(texte):
    memoire = charger_memoire()

    souvenir = {
        "texte": texte,
        "date": datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    }

    memoire.append(souvenir)
    sauvegarder_memoire(memoire)

    print("ORION : Souvenir enregistré.")


def afficher_memoire():
    memoire = charger_memoire()

    if not memoire:
        print("ORION : Ma mémoire est encore vide.")
        return

    print("\n===== MÉMOIRE D'ORION =====")

    for numero, souvenir in enumerate(memoire, start=1):
        print(f"{numero}. {souvenir['texte']}")
        print(f"   Date : {souvenir['date']}")


def supprimer_memoire():
    sauvegarder_memoire([])
    print("ORION : Ma mémoire a été vidée.")


if __name__ == "__main__":
    while True:
        print("\n===== ORION MEMORY =====")
        print("1. Enregistrer un souvenir")
        print("2. Consulter ma mémoire")
        print("3. Effacer ma mémoire")
        print("4. Quitter")

        choix = input("\nVotre choix : ")

        if choix == "1":
            texte = input("Que dois-je retenir ? ")
            if texte.strip():
                ajouter_souvenir(texte)

        elif choix == "2":
            afficher_memoire()

        elif choix == "3":
            confirmation = input("Confirmer l'effacement ? (oui/non) ")
            if confirmation.lower() == "oui":
                supprimer_memoire()

        elif choix == "4":
            print("ORION : À bientôt.")
            break

        else:
            print("ORION : Choix invalide.")
