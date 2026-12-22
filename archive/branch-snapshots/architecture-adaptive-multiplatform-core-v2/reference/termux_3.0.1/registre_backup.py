import json
from pathlib import Path
from datetime import datetime, timezone

FICHIER_REGISTRE = Path("data/acquisitions.json")


def charger_registre():
    FICHIER_REGISTRE.parent.mkdir(parents=True, exist_ok=True)

    if not FICHIER_REGISTRE.exists():
        return []

    try:
        with FICHIER_REGISTRE.open("r", encoding="utf-8") as fichier:
            donnees = json.load(fichier)

        if not isinstance(donnees, list):
            return []

        return donnees

    except (json.JSONDecodeError, OSError):
        return []


def enregistrer_acquisition(url, nom, categorie, niveau, autorisation):
    registre = charger_registre()

    entree = {
        "nom": nom,
        "source": url,
        "categorie": categorie,
        "niveau": niveau,
        "autorisation": bool(autorisation),
        "date": datetime.now(timezone.utc).isoformat(),
        "statut": "AUTORISEE"
    }

    registre.append(entree)

    temporaire = FICHIER_REGISTRE.with_suffix(".tmp")

    with temporaire.open("w", encoding="utf-8") as fichier:
        json.dump(registre, fichier, ensure_ascii=False, indent=4)

    temporaire.replace(FICHIER_REGISTRE)

    return entree


def afficher_acquisitions():
    registre = charger_registre()

    if not registre:
        print("ORION : Aucune acquisition enregistrée.")
        return

    for numero, entree in enumerate(registre, start=1):
        print(f"\nAcquisition n°{numero}")
        print("Nom :", entree["nom"])
        print("Source :", entree["source"])
        print("Catégorie :", entree["categorie"])
        print("Niveau :", entree["niveau"])
        print("Autorisation :", entree["autorisation"])
        print("Date :", entree["date"])
        print("Statut :", entree["statut"])
