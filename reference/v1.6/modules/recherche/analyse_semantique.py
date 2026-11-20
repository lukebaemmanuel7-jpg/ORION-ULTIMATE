import re

from modules.conversation.intentions import normaliser
from modules.conversation.classement import extraire_mots


NEGATIONS = {
    "ne", "n", "pas", "jamais",
    "aucun", "aucune", "sans"
}

SEUIL_CONCEPTS = 2
SEUIL_COMPARAISON = 3

# Concepts qui indiquent principalement le sujet général.
CONCEPTS_SUJET_GENERIQUES = {
    "fibre", "optique", "reseau", "reseaux", "internet"
}


def extraire_affirmations(contenu):
    """Extrait des phrases candidates à l'analyse."""

    if not isinstance(contenu, str):
        return []

    phrases = re.split(r"(?<=[.!?;])\s+", contenu.strip())

    affirmations = []

    for phrase in phrases:
        phrase = phrase.strip()

        if not phrase:
            continue

        mots = extraire_mots(phrase)
        concepts = mots - NEGATIONS

        if concepts:
            affirmations.append({
                "texte": phrase,
                "concepts": sorted(concepts),
                "negation": bool(mots & NEGATIONS)
            })

    return affirmations[:30]


def comparer_affirmations(affirmation_a, affirmation_b):
    """Classe deux affirmations selon leurs indices lexicaux."""

    concepts_a = set(affirmation_a.get("concepts", []))
    concepts_b = set(affirmation_b.get("concepts", []))

    communs = concepts_a & concepts_b
    total = len(communs)

    negation_a = bool(affirmation_a.get("negation"))
    negation_b = bool(affirmation_b.get("negation"))

    contradiction = (
        total >= SEUIL_CONCEPTS
        and negation_a != negation_b
    )

    if contradiction:
        statut = "contradiction_potentielle"
    elif total >= SEUIL_COMPARAISON:
        couverture_a = total / max(1, len(concepts_a))
        couverture_b = total / max(1, len(concepts_b))

        concepts_informatifs = communs - CONCEPTS_SUJET_GENERIQUES

        if couverture_a >= 0.8 and couverture_b >= 0.8:
            statut = "confirmation"
        elif concepts_informatifs:
            statut = "complementaire"
        else:
            statut = "sujet_commun"
    elif total >= 2:
        statut = "sujet_commun"
    else:
        statut = "indetermine"

    return {
        "concepts_communs": sorted(communs),
        "nombre_concepts_communs": total,
        "contradiction_potentielle": contradiction,
        "statut": statut,
        "affirmation_a": affirmation_a.get("texte"),
        "affirmation_b": affirmation_b.get("texte"),
        "verification_requise": contradiction
    }


def analyser_resultats(resultats):
    """Analyse les affirmations et compare les résultats."""

    if not isinstance(resultats, list):
        return {
            "affirmations": [],
            "comparaisons": []
        }

    affirmations = []

    for resultat in resultats:
        if not isinstance(resultat, dict):
            continue

        contenu = resultat.get("contenu", "")
        source = resultat.get("source_type")

        for affirmation in extraire_affirmations(contenu):
            affirmation["source_type"] = source
            affirmations.append(affirmation)

    comparaisons = []

    for i in range(len(affirmations)):
        for j in range(i + 1, len(affirmations)):
            a = affirmations[i]
            b = affirmations[j]

            if a["source_type"] == b["source_type"]:
                continue

            comparaison = comparer_affirmations(a, b)

            if comparaison["nombre_concepts_communs"] >= SEUIL_COMPARAISON:
                comparaison["source_a"] = a["source_type"]
                comparaison["source_b"] = b["source_type"]
                comparaisons.append(comparaison)

    return {
        "affirmations": affirmations,
        "comparaisons": comparaisons
    }
