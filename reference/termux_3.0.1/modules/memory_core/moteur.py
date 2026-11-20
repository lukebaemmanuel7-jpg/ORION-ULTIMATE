import sqlite3
import re
from pathlib import Path
from datetime import datetime, timezone

from .securite import normaliser, empreinte, extraire_mots


BASE = Path(__file__).resolve().parents[2]
DOSSIER = BASE / "data" / "memory_core"
DATABASE = DOSSIER / "orion_memory.db"


def maintenant():
    return datetime.now(timezone.utc).isoformat()


def connexion():
    DOSSIER.mkdir(parents=True, exist_ok=True)

    db = sqlite3.connect(DATABASE, timeout=15)
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA foreign_keys=ON")
    db.execute("PRAGMA busy_timeout=15000")

    return db


def initialiser():
    with connexion() as db:
        db.executescript("""
            CREATE TABLE IF NOT EXISTS souvenirs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                categorie TEXT NOT NULL,
                domaine TEXT DEFAULT '',
                sujet TEXT NOT NULL,
                contenu TEXT NOT NULL,
                source TEXT DEFAULT '',
                origine TEXT DEFAULT 'ORION',
                empreinte TEXT NOT NULL UNIQUE,
                date_creation TEXT NOT NULL,
                date_modification TEXT NOT NULL,
                actif INTEGER NOT NULL DEFAULT 1
            );

            CREATE TABLE IF NOT EXISTS associations (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                souvenir_a INTEGER NOT NULL,
                souvenir_b INTEGER NOT NULL,
                relation TEXT NOT NULL,
                poids REAL NOT NULL DEFAULT 1,
                date_creation TEXT NOT NULL,
                UNIQUE(souvenir_a, souvenir_b, relation),
                FOREIGN KEY(souvenir_a) REFERENCES souvenirs(id),
                FOREIGN KEY(souvenir_b) REFERENCES souvenirs(id)
            );

            CREATE TABLE IF NOT EXISTS conversations (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                question TEXT NOT NULL,
                reponse TEXT NOT NULL,
                date_creation TEXT NOT NULL,
                empreinte TEXT NOT NULL UNIQUE
            );

            CREATE TABLE IF NOT EXISTS journal (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                action TEXT NOT NULL,
                element_id INTEGER,
                details TEXT DEFAULT '',
                date_action TEXT NOT NULL
            );

            CREATE INDEX IF NOT EXISTS idx_souvenirs_categorie
            ON souvenirs(categorie);

            CREATE INDEX IF NOT EXISTS idx_souvenirs_domaine
            ON souvenirs(domaine);

            CREATE INDEX IF NOT EXISTS idx_souvenirs_actif
            ON souvenirs(actif);

            CREATE INDEX IF NOT EXISTS idx_conversations_date
            ON conversations(date_creation);
        """)

    return True


def journaliser(db, action, element_id=None, details=""):
    db.execute("""
        INSERT INTO journal(
            action, element_id, details, date_action
        )
        VALUES (?, ?, ?, ?)
    """, (
        action,
        element_id,
        str(details)[:1000],
        maintenant()
    ))


def ajouter_souvenir(
    sujet,
    contenu,
    categorie="personnel",
    domaine="",
    source="",
    origine="ORION"
):
    sujet = str(sujet).strip()
    contenu = str(contenu).strip()

    if not sujet or not contenu:
        return {"statut": "ERREUR", "message": "Sujet ou contenu vide."}

    if len(sujet) > 300 or len(contenu) > 10000:
        return {"statut": "ERREUR", "message": "Contenu trop volumineux."}

    categorie = str(categorie).strip().lower()[:50]
    domaine = str(domaine).strip()[:150]
    source = str(source).strip()[:1000]
    origine = str(origine).strip()[:50]

    cle = empreinte(
        categorie + "|" + domaine + "|" + sujet + "|" + contenu
    )

    date = maintenant()

    with connexion() as db:
        existant = db.execute(
            "SELECT id FROM souvenirs WHERE empreinte=?",
            (cle,)
        ).fetchone()

        if existant:
            return {
                "statut": "DOUBLON",
                "id": existant["id"],
                "message": "Cette information existe déjà."
            }

        curseur = db.execute("""
            INSERT INTO souvenirs(
                categorie, domaine, sujet, contenu,
                source, origine, empreinte,
                date_creation, date_modification
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, (
            categorie, domaine, sujet, contenu,
            source, origine, cle, date, date
        ))

        identifiant = curseur.lastrowid

        journaliser(
            db, "AJOUT", identifiant,
            categorie + " | " + sujet
        )

    return {
        "statut": "OK",
        "id": identifiant,
        "message": "Souvenir enregistré."
    }


def obtenir_souvenir(identifiant):
    with connexion() as db:
        ligne = db.execute("""
            SELECT * FROM souvenirs
            WHERE id=? AND actif=1
        """, (identifiant,)).fetchone()

    return dict(ligne) if ligne else None


def afficher_souvenirs(categorie=None, limite=100):
    with connexion() as db:
        if categorie:
            lignes = db.execute("""
                SELECT * FROM souvenirs
                WHERE actif=1 AND categorie=?
                ORDER BY id DESC LIMIT ?
            """, (categorie, limite)).fetchall()
        else:
            lignes = db.execute("""
                SELECT * FROM souvenirs
                WHERE actif=1
                ORDER BY id DESC LIMIT ?
            """, (limite,)).fetchall()

    return [dict(ligne) for ligne in lignes]


def modifier_souvenir(
    identifiant,
    nouveau_sujet,
    nouveau_contenu,
    confirmer=False
):
    if not confirmer:
        return {"statut": "CONFIRMATION_REQUISE"}

    nouveau_sujet = str(nouveau_sujet).strip()
    nouveau_contenu = str(nouveau_contenu).strip()

    if not nouveau_sujet or not nouveau_contenu:
        return {"statut": "ERREUR"}

    with connexion() as db:
        ancien = db.execute("""
            SELECT * FROM souvenirs
            WHERE id=? AND actif=1
        """, (identifiant,)).fetchone()

        if not ancien:
            return {"statut": "INTROUVABLE"}

        cle = empreinte(
            ancien["categorie"] + "|" +
            ancien["domaine"] + "|" +
            nouveau_sujet + "|" + nouveau_contenu
        )

        conflit = db.execute("""
            SELECT id FROM souvenirs
            WHERE empreinte=? AND id<>? AND actif=1
        """, (cle, identifiant)).fetchone()

        if conflit:
            return {"statut": "DOUBLON"}

        db.execute("""
            UPDATE souvenirs
            SET sujet=?, contenu=?, empreinte=?,
                date_modification=?
            WHERE id=?
        """, (
            nouveau_sujet,
            nouveau_contenu,
            cle,
            maintenant(),
            identifiant
        ))

        journaliser(db, "MODIFICATION", identifiant)

    return {"statut": "OK"}


def supprimer_souvenir(identifiant, confirmer=False):
    if not confirmer:
        return {"statut": "CONFIRMATION_REQUISE"}

    with connexion() as db:
        ligne = db.execute("""
            SELECT id FROM souvenirs
            WHERE id=? AND actif=1
        """, (identifiant,)).fetchone()

        if not ligne:
            return {"statut": "INTROUVABLE"}

        db.execute("""
            UPDATE souvenirs SET actif=0
            WHERE id=?
        """, (identifiant,))

        journaliser(db, "SUPPRESSION", identifiant)

    return {"statut": "OK"}



def rechercher_souvenirs(question, limite=10):
    """Recherche les souvenirs par mots, intentions et pertinence."""

    question_norm = re.sub(r"[^a-z0-9]+", " ", normaliser(question)).strip()
    mots = extraire_mots(question)

    # Détection des intentions exprimées naturellement.
    intentions = {
        "identite": (
            "qui suis je",
            "quel est mon nom",
            "comment je m appelle",
            "mon identite",
            "identite utilisateur",
            "nom de l utilisateur",
            "que sais tu de moi",
            "qu est ce que tu sais de moi",
            "parle moi de moi",
        ),
        "projet": (
            "mon projet",
            "projet orion",
            "developpement orion",
            "mon application",
            "mon assistant",
        ),
    }

    intention = None
    for nom, expressions in intentions.items():
        if any(expression in question_norm for expression in expressions):
            intention = nom
            break

    extensions = {
        "identite": {
            "emmanuel", "appelle", "nom", "utilisateur",
            "identite", "personnel", "assistant"
        },
        "projet": {
            "orion", "assistant", "developpe", "application",
            "android", "apk", "intelligent", "projet"
        },
    }

    synonymes = {
        "projet": {"developpe", "assistant", "application", "orion"},
        "orion": {"assistant", "developpe", "intelligent"},
        "application": {"assistant", "android", "apk"},
        "intelligence": {"ia", "assistant", "intelligent"},
        "developpement": {"developpe", "projet", "application"},
        "nom": {"emmanuel", "appelle", "identite"},
        "identite": {"emmanuel", "personnel", "utilisateur"},
    }

    etendus = set(mots)
    for mot in mots:
        etendus.update(synonymes.get(mot, set()))

    if intention:
        etendus.update(extensions[intention])

    resultats = []

    with connexion() as db:
        lignes = db.execute(
            "SELECT * FROM souvenirs WHERE actif=1"
        ).fetchall()

    for ligne in lignes:
        categorie = normaliser(ligne["categorie"] or "")
        domaine = normaliser(ligne["domaine"] or "")
        sujet = normaliser(ligne["sujet"] or "")
        texte = " ".join(str(ligne[k] or "") for k in (
            "categorie", "domaine", "sujet", "contenu"
        ))

        texte_normalise = re.sub(r"[^a-z0-9]+", " ", normaliser(texte)).strip()
        contenu = extraire_mots(texte)
        communs = mots.intersection(contenu)
        communs_etendus = etendus.intersection(contenu)

        # Les données de test ne doivent pas polluer les réponses personnelles.
        if "test" in categorie or "test" in domaine:
            if intention in ("identite", "projet"):
                continue

        score = 0.0
        score += len(communs) * 24
        score += len(communs_etendus - communs) * 9

        if "personnel" in categorie:
            score += 12

        if intention == "identite":
            if "personnel" in categorie:
                score += 35

            if "emmanuel" in texte_normalise:
                score += 65

            if "appelle" in texte_normalise:
                score += 30

            if "nom" in texte_normalise or "identite" in texte_normalise:
                score += 20

        elif intention == "projet":
            if "orion" in texte_normalise:
                score += 30

            if "projet" in texte_normalise or "developpe" in texte_normalise:
                score += 20

        if "orion" in mots and "orion" in contenu:
            score += 35

        if "projet" in mots and (
            "developpe" in contenu or "assistant" in contenu
        ):
            score += 15

        if sujet and sujet in question_norm:
            score += 15

        if len(communs) >= 2:
            score += 10

        # Évite de retourner des résultats sans lien réel avec la question.
        if score <= 0:
            continue

        resultat = dict(ligne)
        resultat["score"] = round(min(score, 100.0), 2)
        resultats.append(resultat)

    resultats.sort(
        key=lambda x: (
            x["score"],
            x.get("date_modification", "")
        ),
        reverse=True
    )

    return resultats[:max(1, min(int(limite), 30))]

def ajouter_conversation(question, reponse):
    question = str(question).strip()
    reponse = str(reponse).strip()

    if not question or not reponse:
        return {"statut": "ERREUR"}

    cle = empreinte(question + "|" + reponse)

    with connexion() as db:
        db.execute("""
            INSERT OR IGNORE INTO conversations(
                question, reponse, date_creation, empreinte
            )
            VALUES (?, ?, ?, ?)
        """, (question, reponse, maintenant(), cle))

    return {"statut": "OK"}


def rechercher_conversations(question, limite=10):
    """Retrouve les conversations pertinentes sans privilégier
    les réponses anciennes simplement parce qu'elles sont longues."""

    mots = extraire_mots(question)
    if not mots:
        return []

    question_normalisee = normaliser(question)
    resultats = []

    with connexion() as db:
        lignes = db.execute("""
            SELECT * FROM conversations
            ORDER BY id DESC LIMIT 500
        """).fetchall()

    expressions_erreur = (
        "moteur ia local est momentanement indisponible",
        "je n'ai pas trouve de resultat",
        "je n'ai pas de souvenirs personnels",
    )

    for ligne in lignes:
        ancienne_question = str(ligne["question"] or "")
        ancienne_reponse = str(ligne["reponse"] or "")

        if normaliser(ancienne_question) == question_normalisee:
            continue

        if any(e in normaliser(ancienne_reponse)
               for e in expressions_erreur):
            continue

        mots_question = extraire_mots(ancienne_question)
        mots_reponse = extraire_mots(ancienne_reponse[:1200])

        correspondances_question = mots.intersection(mots_question)
        correspondances_reponse = mots.intersection(mots_reponse)

        score = 0.0

        if mots:
            score += (
                len(correspondances_question) / len(mots)
            ) * 75

            score += (
                len(correspondances_reponse) / len(mots)
            ) * 15

        # Reconnaissance du thème ORION.
        if "orion" in mots and "orion" in mots_question:
            score += 25

        if score < 20:
            continue

        resultat = dict(ligne)
        resultat["score"] = round(min(score, 100.0), 2)
        resultats.append(resultat)

    resultats.sort(
        key=lambda x: (
            x["score"],
            x.get("date_creation", "")
        ),
        reverse=True
    )

    return resultats[:max(1, min(int(limite), 20))]


def creer_association(id_a, id_b, relation="associe", poids=1):
    if id_a == id_b:
        return {"statut": "ERREUR"}

    with connexion() as db:
        a = db.execute(
            "SELECT id FROM souvenirs WHERE id=? AND actif=1",
            (id_a,)
        ).fetchone()

        b = db.execute(
            "SELECT id FROM souvenirs WHERE id=? AND actif=1",
            (id_b,)
        ).fetchone()

        if not a or not b:
            return {"statut": "INTROUVABLE"}

        db.execute("""
            INSERT OR IGNORE INTO associations(
                souvenir_a, souvenir_b, relation,
                poids, date_creation
            )
            VALUES (?, ?, ?, ?, ?)
        """, (
            id_a, id_b, str(relation)[:100],
            float(poids), maintenant()
        ))

        journaliser(db, "ASSOCIATION", id_a, str(id_b))

    return {"statut": "OK"}


def rechercher_associations(identifiant):
    with connexion() as db:
        lignes = db.execute("""
            SELECT
                a.id AS association_id,
                a.relation,
                a.poids,
                s.id,
                s.categorie,
                s.sujet,
                s.contenu
            FROM associations a
            JOIN souvenirs s
            ON s.id = CASE
                WHEN a.souvenir_a=? THEN a.souvenir_b
                ELSE a.souvenir_a
            END
            WHERE (a.souvenir_a=? OR a.souvenir_b=?)
            AND s.actif=1
        """, (
            identifiant, identifiant, identifiant
        )).fetchall()

    return [dict(ligne) for ligne in lignes]


def statistiques():
    with connexion() as db:
        total = db.execute("""
            SELECT COUNT(*) FROM souvenirs WHERE actif=1
        """).fetchone()[0]

        categories = db.execute("""
            SELECT categorie, COUNT(*) AS nombre
            FROM souvenirs
            WHERE actif=1
            GROUP BY categorie
            ORDER BY nombre DESC
        """).fetchall()

        associations = db.execute(
            "SELECT COUNT(*) FROM associations"
        ).fetchone()[0]

        conversations = db.execute(
            "SELECT COUNT(*) FROM conversations"
        ).fetchone()[0]

        journal = db.execute(
            "SELECT COUNT(*) FROM journal"
        ).fetchone()[0]

    return {
        "souvenirs": total,
        "categories": [dict(x) for x in categories],
        "associations": associations,
        "conversations": conversations,
        "journal": journal,
        "base": str(DATABASE)
    }


initialiser()
