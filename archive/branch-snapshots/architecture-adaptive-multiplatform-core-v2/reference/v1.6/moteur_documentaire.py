import sqlite3
import hashlib
import re
import csv
import io
import unicodedata

from pathlib import Path
from datetime import datetime, timezone
from collections import Counter

from pypdf import PdfReader
from docx import Document
from bs4 import BeautifulSoup


# ==================================================
# ORION V1.3 - CONFIGURATION
# ==================================================

BASE = Path(__file__).resolve().parent
DOSSIER = BASE / "data" / "documents"
DOSSIER_INDEX = DOSSIER / "index"
DATABASE = DOSSIER_INDEX / "orion_documents.db"

TAILLE_MAX = 20 * 1024 * 1024
TAILLE_PASSAGE = 1200
CHEVAUCHEMENT = 150

FORMATS = {
    ".pdf", ".docx", ".txt",
    ".html", ".htm", ".csv"
}

DOSSIER_INDEX.mkdir(parents=True, exist_ok=True)


# ==================================================
# BASE DE DONNEES
# ==================================================

def connexion():
    db = sqlite3.connect(DATABASE)
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA foreign_keys = ON")
    return db


def initialiser():

    with connexion() as db:

        db.execute("""
            CREATE TABLE IF NOT EXISTS documents (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                nom TEXT NOT NULL,
                format TEXT NOT NULL,
                chemin TEXT NOT NULL UNIQUE,
                taille INTEGER NOT NULL,
                empreinte TEXT NOT NULL UNIQUE,
                date_importation TEXT NOT NULL,
                statut TEXT NOT NULL,
                nombre_passages INTEGER DEFAULT 0,
                domaine TEXT DEFAULT 'general'
            )
        """)

        colonnes = {
            x["name"]
            for x in db.execute(
                "PRAGMA table_info(documents)"
            )
        }

        if "domaine" not in colonnes:
            db.execute("""
                ALTER TABLE documents
                ADD COLUMN domaine TEXT DEFAULT 'general'
            """)

        db.execute("""
            CREATE TABLE IF NOT EXISTS passages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                document_id INTEGER NOT NULL,
                numero INTEGER NOT NULL,
                contenu TEXT NOT NULL,
                FOREIGN KEY(document_id)
                REFERENCES documents(id)
                ON DELETE CASCADE
            )
        """)

        db.execute("""
            CREATE INDEX IF NOT EXISTS index_passages_document
            ON passages(document_id)
        """)


# ==================================================
# NORMALISATION
# ==================================================

def normaliser(texte):

    texte = unicodedata.normalize("NFD", str(texte))

    texte = "".join(
        caractere
        for caractere in texte
        if unicodedata.category(caractere) != "Mn"
    )

    return texte.lower()


def nettoyer(texte):

    return re.sub(r"\s+", " ", texte).strip()


# ==================================================
# CLASSIFICATION INTELLIGENTE
# ==================================================

DOMAINES = {

    "telecommunications": [
        "antenne", "antennes", "fibre optique",
        "fibre", "monomode", "multimode",
        "telecommunication", "telecommunications",
        "reseau", "reseaux", "signal",
        "transmission", "routeur", "radio",
        "frequence", "internet", "modulation",
        "bande passante", "optique", "attenuation",
        "cable", "protocole", "wifi", "mobile"
    ],

    "informatique": [
        "ordinateur", "python", "logiciel",
        "programmation", "algorithme",
        "base de donnees", "serveur",
        "systeme informatique", "application",
        "javascript", "html", "css", "linux"
    ],

    "electronique": [
        "circuit electronique", "arduino",
        "esp32", "resistance", "condensateur",
        "tension", "courant electrique",
        "capteur", "microcontroleur",
        "transistor", "diode", "composant"
    ],

    "sciences": [
        "physique", "chimie", "biologie",
        "astronomie", "mathematique",
        "energie", "atome", "molecule"
    ],

    "ingenierie": [
        "robotique", "mecanique",
        "automatisation", "conception",
        "fabrication", "simulation"
    ]
}


def identifier_domaine(texte):

    contenu = normaliser(texte)
    scores = {}

    for domaine, mots in DOMAINES.items():

        score = 0

        for mot in mots:
            mot_normalise = normaliser(mot)

            if mot_normalise in contenu:
                score += 3 if " " in mot else 1

        scores[domaine] = score

    meilleur = max(scores, key=scores.get)

    if scores[meilleur] == 0:
        return "general"

    return meilleur


def actualiser_classifications():

    with connexion() as db:

        documents = db.execute("""
            SELECT id, domaine
            FROM documents
        """).fetchall()

        for document in documents:

            passages = db.execute("""
                SELECT contenu
                FROM passages
                WHERE document_id = ?
            """, (document["id"],)).fetchall()

            texte = " ".join(
                passage["contenu"]
                for passage in passages
            )

            domaine = identifier_domaine(texte)

            db.execute("""
                UPDATE documents
                SET domaine = ?
                WHERE id = ?
            """, (domaine, document["id"]))

    return "Classifications actualisées."


# ==================================================
# EXTRACTION DOCUMENTAIRE
# ==================================================

def extraire(chemin):

    fichier = Path(chemin)

    if not fichier.is_file():
        raise FileNotFoundError("Document introuvable.")

    if fichier.suffix.lower() not in FORMATS:
        raise ValueError("Format non autorisé.")

    if fichier.stat().st_size > TAILLE_MAX:
        raise ValueError("Document supérieur à 20 Mo.")

    extension = fichier.suffix.lower()

    if extension == ".pdf":

        lecteur = PdfReader(str(fichier), strict=True)

        if lecteur.is_encrypted:
            raise ValueError("PDF protégé.")

        return "\n".join(
            page.extract_text() or ""
            for page in lecteur.pages
        )

    if extension == ".docx":

        document = Document(str(fichier))

        textes = [
            p.text for p in document.paragraphs
        ]

        for tableau in document.tables:
            for ligne in tableau.rows:
                textes.append(
                    " | ".join(
                        cellule.text
                        for cellule in ligne.cells
                    )
                )

        return "\n".join(textes)

    if extension == ".txt":

        donnees = fichier.read_bytes()

        for encodage in (
            "utf-8-sig", "utf-16",
            "cp1252", "latin-1"
        ):
            try:
                return donnees.decode(encodage)
            except UnicodeDecodeError:
                continue

    if extension in (".html", ".htm"):

        html = fichier.read_text(
            encoding="utf-8",
            errors="replace"
        )

        soup = BeautifulSoup(html, "html.parser")

        for element in soup([
            "script", "style", "noscript"
        ]):
            element.decompose()

        return soup.get_text(
            separator="\n",
            strip=True
        )

    if extension == ".csv":

        donnees = fichier.read_bytes()

        try:
            contenu = donnees.decode("utf-8-sig")
        except UnicodeDecodeError:
            contenu = donnees.decode(
                "cp1252", errors="replace"
            )

        lignes = csv.reader(io.StringIO(contenu))

        return "\n".join(
            " | ".join(ligne)
            for ligne in lignes
        )

    raise ValueError("Format non pris en charge.")


# ==================================================
# EMPREINTE NUMERIQUE
# ==================================================

def calculer_empreinte(chemin):

    empreinte = hashlib.sha256()

    with open(chemin, "rb") as fichier:

        for bloc in iter(
            lambda: fichier.read(1024 * 1024),
            b""
        ):
            empreinte.update(bloc)

    return empreinte.hexdigest()


# ==================================================
# DECOUPAGE
# ==================================================

def decouper_texte(texte):

    texte = nettoyer(texte)

    if not texte:
        return []

    passages = []
    debut = 0

    while debut < len(texte):

        fin = min(
            debut + TAILLE_PASSAGE,
            len(texte)
        )

        if fin < len(texte):

            limite = texte.rfind(
                " ", debut + 800, fin
            )

            if limite > debut:
                fin = limite

        passage = texte[debut:fin].strip()

        if passage:
            passages.append(passage)

        if fin >= len(texte):
            break

        debut = max(
            fin - CHEVAUCHEMENT,
            debut + 1
        )

    return passages


# ==================================================
# IMPORTATION
# ==================================================

def importer_document(chemin):

    fichier = Path(chemin).expanduser().resolve()

    try:

        texte = extraire(fichier)

        if not texte.strip():
            return {
                "succes": False,
                "message": "Aucun texte exploitable."
            }

        empreinte = calculer_empreinte(fichier)
        passages = decouper_texte(texte)
        domaine = identifier_domaine(texte)

        with connexion() as db:

            doublon = db.execute("""
                SELECT id FROM documents
                WHERE empreinte = ?
            """, (empreinte,)).fetchone()

            if doublon:
                return {
                    "succes": False,
                    "message": "Document déjà enregistré.",
                    "id": doublon["id"]
                }

            curseur = db.execute("""
                INSERT INTO documents (
                    nom, format, chemin, taille,
                    empreinte, date_importation,
                    statut, nombre_passages, domaine
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, (
                fichier.name,
                fichier.suffix.lower(),
                str(fichier),
                fichier.stat().st_size,
                empreinte,
                datetime.now(timezone.utc).isoformat(),
                "TRAITE",
                len(passages),
                domaine
            ))

            identifiant = curseur.lastrowid

            db.executemany("""
                INSERT INTO passages (
                    document_id, numero, contenu
                )
                VALUES (?, ?, ?)
            """, [
                (identifiant, numero, contenu)
                for numero, contenu
                in enumerate(passages, 1)
            ])

        return {
            "succes": True,
            "message": "Document importé.",
            "id": identifiant,
            "nom": fichier.name,
            "domaine": domaine,
            "passages": len(passages)
        }

    except Exception as erreur:

        return {
            "succes": False,
            "message": str(erreur)
        }


# ==================================================
# RECHERCHE MULTICRITERE
# ==================================================

MOTS_INUTILES = {
    "le", "la", "les", "un", "une", "des",
    "de", "du", "et", "ou", "dans", "sur",
    "pour", "avec", "est", "sont", "que",
    "qui", "comment", "pourquoi", "quoi",
    "quel", "quelle", "quels", "quelles",
    "donne", "explique", "moi"
}


def rechercher(question, limite=10):

    termes = re.findall(
        r"\w+", normaliser(question)
    )

    termes = [
        mot for mot in termes
        if len(mot) > 1
        and mot not in MOTS_INUTILES
    ]

    if not termes:
        return []

    with connexion() as db:

        resultats = db.execute("""
            SELECT
                p.id, p.numero, p.contenu,
                d.id AS document_id,
                d.nom, d.format, d.chemin,
                d.domaine, d.date_importation
            FROM passages p
            JOIN documents d
            ON d.id = p.document_id
        """).fetchall()

    classes = []

    for resultat in resultats:

        contenu = normaliser(
            resultat["contenu"]
        )

        scores = sum(
            contenu.count(mot)
            for mot in termes
        )

        couverture = sum(
            1 for mot in termes
            if mot in contenu
        )

        if scores > 0:

            element = dict(resultat)

            element["score"] = (
                couverture * 10 + scores
            )

            classes.append(element)

    classes.sort(
        key=lambda x: (
            x["score"],
            x["date_importation"]
        ),
        reverse=True
    )

    return classes[:max(1, min(int(limite), 50))]


# ==================================================
# AFFICHAGE
# ==================================================

def afficher_resultats(question):

    resultats = rechercher(question)

    if not resultats:
        return "ORION : Aucun résultat trouvé."

    lignes = [
        "ORION : Informations retrouvées :"
    ]

    for resultat in resultats:

        lignes.extend([
            "",
            f"Document : {resultat['nom']}",
            f"Domaine : {resultat['domaine']}",
            f"Passage : {resultat['numero']}",
            f"Pertinence : {resultat['score']}",
            f"Contenu : {resultat['contenu']}"
        ])

    lignes.append(
        "\nSources : documents indexés dans ORION."
    )

    return "\n".join(lignes)


# ==================================================
# LISTE ET STATISTIQUES
# ==================================================

def lister_documents():

    with connexion() as db:

        resultats = db.execute("""
            SELECT * FROM documents
            ORDER BY date_importation DESC
        """).fetchall()

        return [dict(x) for x in resultats]


def statistiques():

    with connexion() as db:

        documents = db.execute(
            "SELECT COUNT(*) FROM documents"
        ).fetchone()[0]

        passages = db.execute(
            "SELECT COUNT(*) FROM passages"
        ).fetchone()[0]

        domaines = db.execute("""
            SELECT domaine, COUNT(*)
            FROM documents
            GROUP BY domaine
        """).fetchall()

    return {
        "documents": documents,
        "passages": passages,
        "domaines": dict(domaines),
        "base": str(DATABASE)
    }


# ==================================================
# SUPPRESSION
# ==================================================

def supprimer(identifiant):

    with connexion() as db:

        curseur = db.execute(
            "DELETE FROM documents WHERE id = ?",
            (int(identifiant),)
        )

        return curseur.rowcount > 0


# ==================================================
# INTERFACE
# ==================================================

def menu():

    print("\n================================")
    print("       ORION V1.3")
    print("   MOTEUR DOCUMENTAIRE")
    print("================================")

    print("""
Commandes :
importer chemin
rechercher question
liste
stats
reclassifier
supprimer identifiant
aide
quitter
""")

    while True:

        try:

            commande = input(
                "\nORION DOC > "
            ).strip()

            if not commande:
                continue

            cmd = commande.lower()

            if cmd == "quitter":

                print("ORION : Gestionnaire fermé.")
                break

            elif cmd == "aide":

                print(
                    "Commandes : importer, rechercher, "
                    "liste, stats, reclassifier, "
                    "supprimer, quitter."
                )

            elif cmd.startswith("importer "):

                chemin = commande[9:].strip().strip('"')
                print(importer_document(chemin))

            elif cmd.startswith("rechercher "):

                question = commande[11:].strip()
                print(afficher_resultats(question))

            elif cmd == "liste":

                for document in lister_documents():

                    print(
                        f"\nID : {document['id']}"
                        f"\nNom : {document['nom']}"
                        f"\nDomaine : {document['domaine']}"
                        f"\nStatut : {document['statut']}"
                    )

            elif cmd == "stats":

                print(statistiques())

            elif cmd == "reclassifier":

                print(actualiser_classifications())

            elif cmd.startswith("supprimer "):

                try:

                    identifiant = int(
                        commande[10:].strip()
                    )

                    print(
                        "Document supprimé."
                        if supprimer(identifiant)
                        else "Document introuvable."
                    )

                except ValueError:

                    print("Identifiant invalide.")

            else:

                print("Commande inconnue. Tape aide.")

        except KeyboardInterrupt:

            print("\nUtilise la commande quitter.")

        except Exception as erreur:

            print(f"Erreur : {erreur}")


# ==================================================
# INITIALISATION
# ==================================================

initialiser()


if __name__ == "__main__":
    menu()
