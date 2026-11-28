import binascii
import os
import re
import sqlite3
import unicodedata

from pathlib import Path
from datetime import datetime, timezone
from contextlib import contextmanager
from cryptography.exceptions import InvalidTag
from modules.paths import DOCUMENTS_DIR
from modules.security_gateway.gateway import encrypt_text, decrypt_text


BASE = Path(__file__).resolve().parents[2]
DOSSIER = DOCUMENTS_DIR / "index"
DATABASE = DOSSIER / "orion_documents.db"
CONTEXTE_CHIFFREMENT = b"orion-document-passage-v1"
MAX_PASSAGES_RECHERCHE = 5000


def _dechiffrer_passage(enveloppe):
    """Retourne None pour une ligne altérée sans masquer une clé locale invalide."""
    try:
        return decrypt_text(enveloppe, CONTEXTE_CHIFFREMENT)
    except (InvalidTag, ValueError, UnicodeDecodeError, binascii.Error):
        return None

DOSSIER.mkdir(parents=True, exist_ok=True, mode=0o700)
try:
    os.chmod(DOSSIER, 0o700)
except OSError:
    pass


# ==================================================
# CLASSIFICATION DOCUMENTAIRE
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


MOTS_INUTILES = {
    "le", "la", "les", "un", "une", "des",
    "de", "du", "et", "ou", "dans", "sur",
    "pour", "avec", "est", "sont", "que",
    "qui", "comment", "pourquoi", "quoi",
    "quel", "quelle", "quels", "quelles",
    "donne", "explique", "moi"
}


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
    return re.sub(r"\s+", " ", str(texte)).strip()


def identifier_domaine(texte):
    contenu = normaliser(texte)

    scores = {
        domaine: 0
        for domaine in DOMAINES
    }

    for domaine, mots in DOMAINES.items():
        for mot in mots:
            expression = normaliser(mot)

            if " " in expression:
                if expression in contenu:
                    scores[domaine] += 3
            else:
                if re.search(
                    r"\b" + re.escape(expression) + r"\b",
                    contenu
                ):
                    scores[domaine] += 1

    meilleur = max(scores, key=scores.get)

    if scores[meilleur] == 0:
        return "general"

    return meilleur


# ==================================================
# CONNEXION SQLITE
# ==================================================

@contextmanager
def connexion():
    """Connexion SQLite courte : transaction explicite et fermeture garantie."""
    DOSSIER.mkdir(parents=True, exist_ok=True, mode=0o700)
    try:
        os.chmod(DOSSIER, 0o700)
    except OSError:
        pass
    db = sqlite3.connect(DATABASE, timeout=15)
    try:
        os.chmod(DATABASE, 0o600)
    except OSError:
        pass
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA foreign_keys = ON")
    db.execute("PRAGMA busy_timeout = 15000")
    try:
        yield db
        db.commit()
    except Exception:
        db.rollback()
        raise
    finally:
        db.close()


# ==================================================
# INITIALISATION ET MIGRATION
# ==================================================

def initialiser():
    with connexion() as db:

        db.execute("""
            CREATE TABLE IF NOT EXISTS documents (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                nom TEXT NOT NULL,
                format TEXT NOT NULL,
                chemin TEXT NOT NULL UNIQUE,
                taille INTEGER NOT NULL,
                empreinte TEXT NOT NULL,
                date_importation TEXT NOT NULL,
                statut TEXT NOT NULL,
                nombre_passages INTEGER DEFAULT 0,
                domaine TEXT DEFAULT 'general'
            )
        """)

        colonnes = {
            ligne["name"]
            for ligne in db.execute(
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

        db.execute("""
            CREATE INDEX IF NOT EXISTS index_documents_nom
            ON documents(nom)
        """)

        db.execute("""
            CREATE INDEX IF NOT EXISTS index_documents_empreinte
            ON documents(empreinte)
        """)

        # Chiffrer à la première ouverture les passages historiques en clair.
        # Une erreur d'authentification interrompt la migration sans écraser
        # les données qui ne peuvent pas être déchiffrées.
        passages_existants = db.execute(
            "SELECT id, contenu FROM passages"
        ).fetchall()
        for passage in passages_existants:
            contenu = passage["contenu"]
            if contenu.startswith("ORION2.8:"):
                # Une ligne altérée est conservée et isolée ; une clé absente
                # ou invalide continue, elle, de faire échouer le démarrage.
                _dechiffrer_passage(contenu)
            else:
                db.execute(
                    "UPDATE passages SET contenu=? WHERE id=?",
                    (encrypt_text(contenu, CONTEXTE_CHIFFREMENT), passage["id"])
                )


# ==================================================
# ENREGISTREMENT DOCUMENT
# ==================================================

def enregistrer_document(
    nom, format_fichier, chemin, taille, empreinte
):
    with connexion() as db:

        existant = db.execute("""
            SELECT id
            FROM documents
            WHERE empreinte = ?
            LIMIT 1
        """, (empreinte,)).fetchone()

        if existant:
            document_existant = db.execute(
                "SELECT chemin FROM documents WHERE id=?",
                (existant["id"],)
            ).fetchone()
            return {
                "succes": False,
                "message": "Ce document existe déjà.",
                "id": existant["id"],
                "chemin": document_existant["chemin"] if document_existant else None
            }

        domaine = identifier_domaine(nom)

        curseur = db.execute("""
            INSERT INTO documents (
                nom, format, chemin, taille,
                empreinte, date_importation,
                statut, nombre_passages, domaine
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, (
            nom,
            format_fichier,
            str(chemin),
            taille,
            empreinte,
            datetime.now(timezone.utc).isoformat(),
            "IMPORTE",
            0,
            domaine
        ))

        return {
            "succes": True,
            "message": "Document enregistré.",
            "id": curseur.lastrowid,
            "domaine": domaine
        }


# ==================================================
# ENREGISTREMENT DES PASSAGES
# ==================================================

def enregistrer_passages(document_id, passages):

    passages = [
        nettoyer(texte)
        for texte in passages
        if texte and nettoyer(texte)
    ]

    with connexion() as db:

        existe = db.execute("""
            SELECT id
            FROM documents
            WHERE id = ?
        """, (document_id,)).fetchone()

        if not existe:
            return False

        db.execute("""
            DELETE FROM passages
            WHERE document_id = ?
        """, (document_id,))

        db.executemany("""
            INSERT INTO passages (
                document_id, numero, contenu
            )
            VALUES (?, ?, ?)
        """, [
            (
                document_id,
                numero,
                encrypt_text(texte, CONTEXTE_CHIFFREMENT)
            )
            for numero, texte in enumerate(passages, start=1)
        ])

        contenu_total = " ".join(passages)
        domaine = identifier_domaine(contenu_total)

        db.execute("""
            UPDATE documents
            SET statut = ?,
                nombre_passages = ?,
                domaine = ?
            WHERE id = ?
        """, (
            "TRAITE",
            len(passages),
            domaine,
            document_id
        ))

    return True


# ==================================================
# RECHERCHE DOCUMENTAIRE CLASSEE
# ==================================================

def rechercher_passages(mot_cle, limite=10):

    question = normaliser(nettoyer(mot_cle))

    if not question:
        return []

    termes = [
        mot for mot in re.findall(r"\w+", question)
        if len(mot) > 1 and mot not in MOTS_INUTILES
    ]

    if not termes:
        return []

    try:
        limite = max(1, min(int(limite), 50))
    except (TypeError, ValueError):
        limite = 10

    with connexion() as db:

        lignes = db.execute("""
            SELECT
                p.id,
                p.numero,
                p.contenu,
                d.nom,
                d.format,
                d.chemin,
                d.id AS document_id,
                d.domaine,
                d.date_importation
            FROM passages p
            JOIN documents d
                ON d.id = p.document_id
            ORDER BY d.date_importation DESC, p.numero ASC
            LIMIT ?
        """, (MAX_PASSAGES_RECHERCHE,)).fetchall()

    resultats = []

    for ligne in lignes:

        contenu_clair = _dechiffrer_passage(ligne["contenu"])
        if contenu_clair is None:
            # Un passage altéré ne doit pas rendre tous les documents inutilisables.
            continue
        contenu = normaliser(contenu_clair)

        # Match whole words to avoid counting fragments inside unrelated words.
        occurrences = {
            terme: len(re.findall(r"\b" + re.escape(terme) + r"\b", contenu))
            for terme in termes
        }
        scores = sum(occurrences.values())
        couverture = sum(1 for nombre in occurrences.values() if nombre > 0)

        if scores == 0:
            continue

        score = couverture * 10 + scores

        resultat = dict(ligne)
        resultat["contenu"] = contenu_clair
        resultat["score"] = score
        resultat["couverture"] = couverture
        resultat["total_termes"] = len(termes)

        resultats.append(resultat)

    resultats.sort(
        key=lambda x: (
            x["score"],
            x["date_importation"]
        ),
        reverse=True
    )

    return resultats[:limite]


# ==================================================
# CLASSIFICATION EXISTANTE
# ==================================================

def actualiser_classifications():

    with connexion() as db:

        documents = db.execute("""
            SELECT id
            FROM documents
        """).fetchall()

        for document in documents:

            passages = db.execute("""
                SELECT contenu
                FROM passages
                WHERE document_id = ?
            """, (document["id"],)).fetchall()

            contenus = (
                _dechiffrer_passage(passage["contenu"])
                for passage in passages
            )
            contenu = " ".join(texte for texte in contenus if texte is not None)

            domaine = identifier_domaine(contenu)

            db.execute("""
                UPDATE documents
                SET domaine = ?
                WHERE id = ?
            """, (domaine, document["id"]))

    return True


# ==================================================
# GESTION DES DOCUMENTS
# ==================================================

def lister_documents():

    with connexion() as db:

        resultats = db.execute("""
            SELECT *
            FROM documents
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
        "domaines": {
            ligne[0]: ligne[1]
            for ligne in domaines
        },
        "base": str(DATABASE)
    }


def supprimer_document(document_id):
    try:
        document_id = int(document_id)
    except (TypeError, ValueError):
        return False

    with connexion() as db:
        row = db.execute(
            "SELECT chemin FROM documents WHERE id=?",
            (document_id,)
        ).fetchone()
        if not row:
            return False
        curseur = db.execute(
            "DELETE FROM documents WHERE id=?",
            (document_id,)
        )
        deleted = curseur.rowcount > 0

    # Supprimer uniquement la copie privée gérée par ORION, jamais le
    # fichier source original choisi par l'utilisateur.
    if deleted:
        original_root = (DOCUMENTS_DIR / "originaux").resolve()
        original_path = Path(row["chemin"]).resolve()
        try:
            original_path.relative_to(original_root)
            if original_path.is_file():
                original_path.unlink()
        except (ValueError, OSError):
            pass
    return deleted


# ==================================================
# INITIALISATION
# ==================================================

initialiser()
