from modules.recherche.adaptateur_knowledge import rechercher_knowledge
from modules.recherche.adaptateur_documents import rechercher_documents
from modules.recherche.adaptateur_internet import rechercher_internet
from modules.recherche.analyse_semantique import analyser_resultats
from modules.recherche.classement_global import classer_resultats_hybrides


ADAPTATEURS = {
    "knowledge": rechercher_knowledge,
    "document": rechercher_documents,
    "internet": rechercher_internet,
}


def rechercher_hybride(question, limite_par_source=10):
    """
    Interroge les trois sources ORION et rassemble leurs résultats.

    Les résultats de sources différentes sont conservés séparément
    afin de permettre leur comparaison ultérieure.
    """

    if not isinstance(question, str) or not question.strip():
        return {
            "question": "",
            "resultats": [],
            "sources": {},
            "erreurs": {},
        }

    try:
        limite_par_source = int(limite_par_source)
    except (TypeError, ValueError):
        limite_par_source = 10

    limite_par_source = max(1, min(limite_par_source, 50))

    resultats_globaux = []
    etat_sources = {}
    erreurs = {}

    for nom, adaptateur in ADAPTATEURS.items():
        try:
            resultats = adaptateur(
                question.strip(),
                limite=limite_par_source
            )

            if not isinstance(resultats, list):
                raise TypeError("L'adaptateur n'a pas retourné une liste.")

            resultats_valides = [
                resultat
                for resultat in resultats
                if isinstance(resultat, dict)
                and resultat.get("source_type") == nom
                and str(resultat.get("contenu", "")).strip()
            ]

            resultats_globaux.extend(resultats_valides)

            etat_sources[nom] = {
                "statut": "ok",
                "nombre_resultats": len(resultats_valides),
            }

        except Exception as erreur:
            erreurs[nom] = (
                f"{type(erreur).__name__}: {erreur}"
            )

            etat_sources[nom] = {
                "statut": "erreur",
                "nombre_resultats": 0,
            }

    resultats_classes = classer_resultats_hybrides(
        question.strip(),
        resultats_globaux
    )

    try:
        analyse_semantique = analyser_resultats(resultats_classes)
    except Exception as erreur:
        erreurs["analyse_semantique"] = (
            f"{type(erreur).__name__}: {erreur}"
        )
        analyse_semantique = {
            "affirmations": [],
            "comparaisons": [],
        }

    return {
        "question": question.strip(),
        "resultats": resultats_classes,
        "sources": etat_sources,
        "erreurs": erreurs,
        "analyse_semantique": analyse_semantique,
    }
