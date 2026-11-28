import hashlib
import os
import re
import shutil
import tempfile
from pathlib import Path

from modules.documents.extracteurs import extraire
from modules.paths import DOCUMENTS_DIR
from modules.documents.registre_documents import (
    enregistrer_document,
    enregistrer_passages,
    supprimer_document,
)

BASE = Path(__file__).resolve().parents[2]
DOSSIER_ORIGINAUX = DOCUMENTS_DIR / "originaux"

TAILLE_PASSAGE = 1200
CHEVAUCHEMENT = 150
TAILLE_TEXTE_MAX = 5 * 1024 * 1024


def calculer_empreinte(chemin):
    empreinte = hashlib.sha256()
    with open(chemin, "rb") as fichier:
        for bloc in iter(lambda: fichier.read(1024 * 1024), b""):
            empreinte.update(bloc)
    return empreinte.hexdigest()


def decouper_texte(texte):
    texte = re.sub(r"\s+", " ", str(texte)).strip()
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


def _copier_original(fichier, empreinte):
    DOSSIER_ORIGINAUX.mkdir(parents=True, exist_ok=True, mode=0o700)
    try:
        os.chmod(DOSSIER_ORIGINAUX, 0o700)
    except OSError:
        pass
    extension = fichier.suffix.lower()
    destination = DOSSIER_ORIGINAUX / f"{empreinte}{extension}"
    if destination.exists():
        try:
            os.chmod(destination, 0o600)
        except OSError:
            pass
        return destination, False

    descripteur, nom_temporaire = tempfile.mkstemp(
        prefix=f".{empreinte}.", suffix=".tmp", dir=DOSSIER_ORIGINAUX
    )
    temporaire = Path(nom_temporaire)
    try:
        with os.fdopen(descripteur, "wb") as sortie, open(fichier, "rb") as source:
            shutil.copyfileobj(source, sortie, length=1024 * 1024)
            sortie.flush()
            os.fsync(sortie.fileno())
        os.chmod(temporaire, 0o600)
        os.replace(temporaire, destination)
        os.chmod(destination, 0o600)
        return destination, True
    finally:
        if temporaire.exists():
            temporaire.unlink()


def importer_document(chemin):
    fichier = Path(chemin).expanduser().resolve()
    if not fichier.is_file():
        return {"succes": False, "message": "Fichier introuvable."}

    copie_creee = False
    document_id = None
    destination = None

    try:
        texte = extraire(fichier)
        if len(texte) > TAILLE_TEXTE_MAX:
            return {
                "succes": False,
                "message": "Document trop volumineux après extraction : limite de 5 Mo de texte."
            }
        if not texte.strip():
            return {
                "succes": False,
                "message": "Aucun texte exploitable trouvé."
            }

        empreinte = calculer_empreinte(fichier)
        destination, copie_creee = _copier_original(fichier, empreinte)

        resultat = enregistrer_document(
            nom=fichier.name,
            format_fichier=fichier.suffix.lower(),
            chemin=str(destination),
            taille=fichier.stat().st_size,
            empreinte=empreinte
        )

        if not resultat["succes"]:
            # Un doublon peut référencer exactement la copie privée que nous
            # venons de restaurer (ex. fichier supprimé manuellement). Dans ce
            # cas, conserver la copie réparée ; sinon retirer le doublon orphelin.
            chemin_existant = resultat.get("chemin")
            meme_copie = False
            if chemin_existant:
                try:
                    meme_copie = Path(chemin_existant).resolve() == destination.resolve()
                except OSError:
                    meme_copie = False
            if copie_creee and not meme_copie and destination.exists():
                destination.unlink()
            return resultat

        document_id = resultat["id"]
        passages = decouper_texte(texte)
        if not passages or not enregistrer_passages(document_id, passages):
            supprimer_document(document_id)
            document_id = None
            if copie_creee and destination.exists():
                destination.unlink()
            return {
                "succes": False,
                "message": "Échec d'indexation : enregistrement annulé."
            }

        return {
            "succes": True,
            "message": "Document importé, original conservé et indexé.",
            "document_id": document_id,
            "nom": fichier.name,
            "passages": len(passages),
            "empreinte": empreinte
        }

    except Exception as erreur:
        if document_id is not None:
            try:
                supprimer_document(document_id)
            except Exception:
                pass
        if copie_creee and destination is not None and destination.exists():
            try:
                destination.unlink()
            except OSError:
                pass
        return {
            "succes": False,
            "message": "Importation impossible : fichier invalide, accès refusé ou stockage indisponible."
        }
