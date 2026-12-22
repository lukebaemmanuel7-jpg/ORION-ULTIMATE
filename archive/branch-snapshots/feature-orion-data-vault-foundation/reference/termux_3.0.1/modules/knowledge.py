import sqlite3
from pathlib import Path
from datetime import datetime, timezone


BASE = Path(__file__).resolve().parent.parent
DOSSIER = BASE / "data" / "knowledge"
DATABASE = DOSSIER / "orion_knowledge.db"

DOSSIER.mkdir(parents=True, exist_ok=True)


def connexion():
    return sqlite3.connect(DATABASE)


def initialiser():
    with connexion() as db:
        db.execute("""
            CREATE TABLE IF NOT EXISTS connaissances (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                domaine TEXT NOT NULL,
                sujet TEXT NOT NULL,
                contenu TEXT NOT NULL,
                source TEXT,
                date_creation TEXT NOT NULL
            )
        """)

        db.execute("""
            CREATE INDEX IF NOT EXISTS index_domaine
            ON connaissances(domaine)
        """)


def ajouter(domaine, sujet, contenu, source=""):
    domaine = domaine.strip()
    sujet = sujet.strip()
    contenu = contenu.strip()
    source = source.strip()

    if not domaine or not sujet or not contenu:
        return "Erreur : domaine, sujet et contenu obligatoires."

    with connexion() as db:
        existe = db.execute("""
            SELECT id FROM connaissances
            WHERE LOWER(domaine) = LOWER(?)
            AND LOWER(sujet) = LOWER(?)
            AND LOWER(contenu) = LOWER(?)
        """, (domaine, sujet, contenu)).fetchone()

        if existe:
            return "Cette connaissance existe déjà."

        db.execute("""
            INSERT INTO connaissances
            (domaine, sujet, contenu, source, date_creation)
            VALUES (?, ?, ?, ?, ?)
        """, (
            domaine,
            sujet,
            contenu,
            source,
            datetime.now(timezone.utc).isoformat()
        ))

    return "Connaissance enregistrée avec succès."


def rechercher(mot_cle):
    mot_cle = mot_cle.strip()

    if not mot_cle:
        return []

    terme = f"%{mot_cle}%"

    with connexion() as db:
        db.row_factory = sqlite3.Row

        resultats = db.execute("""
            SELECT * FROM connaissances
            WHERE domaine LIKE ?
            OR sujet LIKE ?
            OR contenu LIKE ?
            ORDER BY date_creation DESC
        """, (terme, terme, terme)).fetchall()

        return [dict(x) for x in resultats]


def afficher_tout():
    with connexion() as db:
        db.row_factory = sqlite3.Row

        resultats = db.execute("""
            SELECT * FROM connaissances
            ORDER BY id DESC
        """).fetchall()

        return [dict(x) for x in resultats]


def supprimer(identifiant):
    with connexion() as db:
        curseur = db.execute(
            "DELETE FROM connaissances WHERE id = ?",
            (identifiant,)
        )

        return curseur.rowcount > 0


def statistiques():
    with connexion() as db:
        total = db.execute(
            "SELECT COUNT(*) FROM connaissances"
        ).fetchone()[0]

        domaines = db.execute("""
            SELECT COUNT(DISTINCT domaine)
            FROM connaissances
        """).fetchone()[0]

    return {
        "connaissances": total,
        "domaines": domaines,
        "base": str(DATABASE)
    }


initialiser()
