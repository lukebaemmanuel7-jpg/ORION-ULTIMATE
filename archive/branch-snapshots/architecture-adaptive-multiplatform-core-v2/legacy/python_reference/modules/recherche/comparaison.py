from modules.conversation.classement import extraire_mots


SEUIL_FORTE = 0.70
SEUIL_PARTIELLE = 0.20


def comparer_deux_resultats(resultat_a, resultat_b):
    """
    Compare deux contenus en tenant compte de leur longueur.
    Une différence textuelle ne constitue pas une contradiction.
    """

    contenu_a = str(resultat_a.get("contenu", "")).strip()
    contenu_b = str(resultat_b.get("contenu", "")).strip()

    mots_a = extraire_mots(contenu_a)
    mots_b = extraire_mots(contenu_b)

    communs = mots_a & mots_b

    if not mots_a or not mots_b:
        couverture_a = 0.0
        couverture_b = 0.0
    else:
        couverture_a = len(communs) / len(mots_a)
        couverture_b = len(communs) / len(mots_b)

    score = (
        (couverture_a + couverture_b) / 2
    )

    if score >= SEUIL_FORTE:
        statut = "similarite_forte"
    elif score >= SEUIL_PARTIELLE:
        statut = "similarite_partielle"
    else:
        statut = "similarite_faible"

    return {
        "statut": statut,
        "similarite": round(score, 3),
        "couverture_a": round(couverture_a, 3),
        "couverture_b": round(couverture_b, 3),
        "source_a": resultat_a.get("source_type"),
        "source_b": resultat_b.get("source_type"),
        "titre_a": resultat_a.get("titre"),
        "titre_b": resultat_b.get("titre"),
        "reference_a": resultat_a.get("reference"),
        "reference_b": resultat_b.get("reference"),
        "conclusion": (
            "Forte similarité textuelle."
            if statut == "similarite_forte"
            else "Informations partiellement communes."
            if statut == "similarite_partielle"
            else "Faible similarité textuelle."
        ),
        "contradiction_detectee": False
    }


def comparer_sources(resultats):
    """
    Compare toutes les paires de résultats.
    """

    if not isinstance(resultats, list):
        return []

    comparaisons = []

    for i in range(len(resultats)):
        resultat_a = resultats[i]

        if not isinstance(resultat_a, dict):
            continue

        for j in range(i + 1, len(resultats)):
            resultat_b = resultats[j]

            if not isinstance(resultat_b, dict):
                continue

            if not str(resultat_a.get("contenu", "")).strip():
                continue

            if not str(resultat_b.get("contenu", "")).strip():
                continue

            comparaisons.append(
                comparer_deux_resultats(
                    resultat_a,
                    resultat_b
                )
            )

    return comparaisons
