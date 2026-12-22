import json
import sqlite3

from pathlib import Path

from .moteur import (
    BASE,
    connexion,
    ajouter_souvenir,
    maintenant,
    journaliser
)
from .securite import empreinte


def migrer_donnees_existantes():
    rapport = {
        "souvenirs": 0,
        "conversations": 0,
        "connaissances": 0,
        "doublons": 0,
        "erreurs": []
    }

    # ----------------------------------------
    # 1. Souvenirs personnels
    # ----------------------------------------

    fichier = BASE / "data" / "memory.json"

    if fichier.exists():
        try:
            donnees = json.loads(
                fichier.read_text(encoding="utf-8")
            )

            if not isinstance(donnees, list):
                raise ValueError("Format JSON inattendu")

            for element in donnees:
                if not isinstance(element, dict):
                    continue

                contenu = str(element.get("texte", "")).strip()

                if not contenu:
                    continue

                resultat = ajouter_souvenir(
                    sujet="Souvenir personnel",
                    contenu=contenu,
                    categorie="personnel",
                    origine="migration_memory_json"
                )

                if resultat["statut"] == "OK":
                    rapport["souvenirs"] += 1
                elif resultat["statut"] == "DOUBLON":
                    rapport["doublons"] += 1

        except Exception as erreur:
            rapport["erreurs"].append(
                "memory.json : " + str(erreur)
            )

    # ----------------------------------------
    # 2. Historique conversationnel
    # ----------------------------------------

    fichier = BASE / "data" / "history.json"

    if fichier.exists():
        try:
            donnees = json.loads(
                fichier.read_text(encoding="utf-8")
            )

            if not isinstance(donnees, list):
                raise ValueError("Format JSON inattendu")

            with connexion() as db:
                for element in donnees:
                    if not isinstance(element, dict):
                        continue

                    question = str(
                        element.get("utilisateur", "")
                    ).strip()

                    reponse = str(
                        element.get("orion", "")
                    ).strip()

                    date = str(element.get("date", "")).strip()

                    if not question or not reponse:
                        continue

                    cle = empreinte(
                        question + "|" + reponse + "|" + date
                    )

                    existe = db.execute(
                        "SELECT id FROM conversations WHERE empreinte=?",
                        (cle,)
                    ).fetchone()

                    if existe:
                        rapport["doublons"] += 1
                        continue

                    curseur = db.execute("""
                        INSERT INTO conversations(
                            question,
                            reponse,
                            date_creation,
                            empreinte
                        )
                        VALUES (?, ?, ?, ?)
                    """, (
                        question[:10000],
                        reponse[:10000],
                        date or maintenant(),
                        cle
                    ))

                    journaliser(
                        db,
                        "IMPORT_CONVERSATION",
                        curseur.lastrowid
                    )

                    rapport["conversations"] += 1

        except Exception as erreur:
            rapport["erreurs"].append(
                "history.json : " + str(erreur)
            )

    # ----------------------------------------
    # 3. Connaissances techniques SQLite
    # ----------------------------------------

    fichier = (
        BASE / "data" / "knowledge" /
        "orion_knowledge.db"
    )

    if fichier.exists():
        source = None

        try:
            uri = fichier.resolve().as_uri() + "?mode=ro"

            source = sqlite3.connect(uri, uri=True)
            source.row_factory = sqlite3.Row

            integrity = source.execute(
                "PRAGMA integrity_check"
            ).fetchone()[0]

            if integrity != "ok":
                raise ValueError(
                    "La base source n'est pas intègre."
                )

            lignes = source.execute("""
                SELECT id, domaine, sujet, contenu, source
                FROM connaissances
            """).fetchall()

            for ligne in lignes:
                resultat = ajouter_souvenir(
                    sujet=ligne["sujet"],
                    contenu=ligne["contenu"],
                    categorie="technique",
                    domaine=ligne["domaine"],
                    source=ligne["source"] or "",
                    origine="migration_knowledge_sqlite"
                )

                if resultat["statut"] == "OK":
                    rapport["connaissances"] += 1
                elif resultat["statut"] == "DOUBLON":
                    rapport["doublons"] += 1

        except Exception as erreur:
            rapport["erreurs"].append(
                "knowledge.db : " + str(erreur)
            )

        finally:
            if source is not None:
                source.close()

    return rapport
