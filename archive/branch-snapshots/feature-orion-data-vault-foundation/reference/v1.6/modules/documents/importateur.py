import hashlib
import re
from pathlib import Path

from modules.documents.extracteurs import extraire
from modules.documents.registre_documents import (
    enregistrer_document,
    enregistrer_passages
)

BASE = Path(__file__).resolve().parents[2]
DOSSIER_ORIGINAUX = BASE / "data" / "documents" / "originaux"

TAILLE_PASSAGE = 1200
CHEVAUCHEMENT = 150


def calculer_empreinte(chemin):
    empreinte = hashlib.sha256()

    with open(chemin, "rb") as fichier:
        for bloc in iter(lambda: fichier.read(1024 * 1024), b""):
            empreinte.update(bloc)

    return empreinte.hexdigest()


def decouper_texte(texte):
    texte = re.sub(r"\s+", " ", texte).strip()

    if not texte:
        return []

    passages = []
    debut = 0
    longueur = len(texte)

    while debut < longueur:
        fin = min(debut + TAILLE_PASSAGE, longueur)

        if fin < longueur:
            limite = texte.rfind(" ", debut + 800, fin)

            if limite > debut:
                fin = limite

        passage = texte[debut:fin].strip()

        if passage:
            passages.append(passage)

        if fin >= longueur:
            break

        debut = max(fin - CHEVAUCHEMENT, debut + 1)

    return passages


def importer_document(chemin):
    fichier = Path(chemin).expanduser().resolve()

    if not fichier.is_file():
        return {"succes": False, "message": "Fichier introuvable."}

    try:
        texte = extraire(fichier)

        if not texte.strip():
            return {
                "succes": False,
                "message": "Aucun texte exploitable trouvé."
            }

        empreinte = calculer_empreinte(fichier)

        resultat = enregistrer_document(
            nom=fichier.name,
            format_fichier=fichier.suffix.lower(),
            chemin=str(fichier),
            taille=fichier.stat().st_size,
            empreinte=empreinte
        )

        if not resultat["succes"]:
            return resultat

        passages = decouper_texte(texte)

        if not enregistrer_passages(resultat["id"], passages):
            return {
                "succes": False,
                "message": "Erreur lors de l'enregistrement des passages."
            }

        return {
            "succes": True,
            "message": "Document importé et indexé.",
            "document_id": resultat["id"],
            "nom": fichier.name,
            "passages": len(passages),
            "empreinte": empreinte
        }

    except Exception as erreur:
        return {
            "succes": False,
            "message": f"Importation impossible : {erreur}"
        }
