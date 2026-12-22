import sqlite3
from contextlib import contextmanager
from pathlib import Path
from datetime import datetime, timezone


BASE = Path(__file__).resolve().parent.parent
DOSSIER = BASE / "data" / "knowledge"
DATABASE = DOSSIER / "orion_knowledge.db"

DOSSIER.mkdir(parents=True, exist_ok=True)


def connexion():
    return sqlite3.connect(DATABASE, timeout=15)


@contextmanager
def session():
    """Transaction SQLite qui ferme systématiquement la connexion."""
    db = connexion()
    try:
        with db:
            yield db
    finally:
        db.close()


def initialiser():
    with session() as db:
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

    with session() as db:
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

    with session() as db:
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
    with session() as db:
        db.row_factory = sqlite3.Row

        resultats = db.execute("""
            SELECT * FROM connaissances
            ORDER BY id DESC
        """).fetchall()

        return [dict(x) for x in resultats]


def supprimer(identifiant):
    with session() as db:
        curseur = db.execute(
            "DELETE FROM connaissances WHERE id = ?",
            (identifiant,)
        )

        return curseur.rowcount > 0


def statistiques():
    with session() as db:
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


def rechercher_pertinente(question, limite=8):
    """Recherche locale tolérante aux accents et classement par recouvrement de termes."""
    import re, unicodedata
    mots_vides = {"comment", "explique", "expliquer", "fonctionnement", "fonctionne", "marche", "donne", "moi", "quel", "quelle", "quels", "quelles", "sont", "pourquoi", "avec", "dans", "pour", "une", "des", "les", "est", "sur", "par", "aux", "plus", "peux", "tu"}
    def normaliser_termes(texte):
        texte = unicodedata.normalize("NFD", str(texte).lower())
        texte = "".join(c for c in texte if unicodedata.category(c) != "Mn")
        mots = {m for m in re.findall(r"[a-z0-9]+", texte) if len(m) > 2 and m not in mots_vides}
        return {m[:-1] if len(m) > 4 and m.endswith("s") else m for m in mots}
    termes = normaliser_termes(question)
    if not termes:
        return []
    with session() as db:
        db.row_factory = sqlite3.Row
        lignes = db.execute("SELECT * FROM connaissances").fetchall()
    classements = []
    for ligne in lignes:
        item = dict(ligne)
        t_sujet = normaliser_termes(item.get("sujet", ""))
        t_domaine = normaliser_termes(item.get("domaine", ""))
        t_contenu = normaliser_termes(item.get("contenu", ""))
        score = len(termes & t_sujet) * 10 + len(termes & t_domaine) * 4 + len(termes & t_contenu)
        if termes and termes.issubset(t_sujet | t_domaine):
            score += 8
        if score > 0:
            item["score"] = score
            classements.append(item)
    classements.sort(key=lambda x: (x["score"], x["date_creation"]), reverse=True)
    return classements[:max(1, min(int(limite), 30))]
