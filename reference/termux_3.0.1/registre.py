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

        return donnees if isinstance(donnees, list) else []

    except (json.JSONDecodeError, OSError):
        raise RuntimeError("Registre illisible : enregistrement interrompu.")


def enregistrer_acquisition(
    url, nom, categorie, niveau, autorisation=False
):
    niveau = niveau.upper().strip()

    if niveau not in {"FAIBLE", "MOYEN", "ELEVE", "BLOQUE"}:
        raise ValueError("Niveau de sécurité inconnu.")

    if niveau == "BLOQUE":
        raise PermissionError("Acquisition bloquée.")

    if niveau == "ELEVE" and autorisation is not True:
        raise PermissionError("Autorisation explicite obligatoire.")

    if niveau not in {"FAIBLE", "MOYEN"} and niveau != "ELEVE":
        raise PermissionError("Acquisition non autorisée.")

    if not isinstance(url, str) or not url.startswith("https://"):
        raise ValueError("Adresse HTTPS obligatoire.")

    if not isinstance(nom, str) or not nom.strip():
        raise ValueError("Nom de document invalide.")

    registre = charger_registre()

    for entree in registre:
        if (
            entree.get("source") == url
            and entree.get("nom") == nom
        ):
            raise ValueError("Ce document est déjà enregistré.")

    entree = {
        "nom": nom.strip(),
        "source": url,
        "categorie": categorie,
        "niveau": niveau,
        "autorisation": autorisation is True,
        "date": datetime.now(timezone.utc).isoformat(),
        "statut": "AUTORISEE"
    }

    registre.append(entree)

    temporaire = FICHIER_REGISTRE.with_suffix(".tmp")

    try:
        with temporaire.open("w", encoding="utf-8") as fichier:
            json.dump(registre, fichier, ensure_ascii=False, indent=4)

        temporaire.replace(FICHIER_REGISTRE)

    finally:
        if temporaire.exists():
            temporaire.unlink()

    return entree


def afficher_acquisitions():
    registre = charger_registre()

    if not registre:
        print("ORION : Aucune acquisition enregistrée.")
        return

    for numero, entree in enumerate(registre, start=1):
        print(f"\nAcquisition n°{numero}")
        print("Nom :", entree.get("nom"))
        print("Source :", entree.get("source"))
        print("Catégorie :", entree.get("categorie"))
        print("Niveau :", entree.get("niveau"))
        print("Autorisation :", entree.get("autorisation"))
        print("Date :", entree.get("date"))
        print("Statut :", entree.get("statut"))
