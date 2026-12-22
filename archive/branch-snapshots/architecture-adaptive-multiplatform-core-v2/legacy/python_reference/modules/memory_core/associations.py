import re

from .moteur import (
    afficher_souvenirs,
    creer_association,
    rechercher_associations
)
from .securite import normaliser


FAMILLES_CONCEPTS = {
    "programmation": {
        "programmation", "programmable", "programme",
        "programmer", "code", "codage", "logiciel",
        "python", "algorithme"
    },
    "electronique": {
        "electronique", "electronique", "circuit",
        "circuits", "composant", "composants",
        "carte", "arduino", "microcontroleur"
    },
    "informatique": {
        "informatique", "ordinateur", "ordinateur",
        "donnees", "logiciel", "systeme", "python"
    },
    "telecommunications": {
        "telecommunication", "telecommunications",
        "fibre", "optique", "reseau", "transmission",
        "signal", "communication"
    },
    "reseaux": {
        "reseau", "internet", "communication",
        "transmission", "connexion", "telecommunication"
    }
}

MOTS_A_IGNORER = {
    "orion", "souvenir", "personnel", "assistant",
    "information", "donnee", "donnees", "systeme",
    "chose", "faire", "etre", "avoir", "dans",
    "avec", "pour", "plus", "cette", "cela",
    "tout", "tous", "leur", "leurs", "comme",
    "mais", "donc", "ainsi", "test", "interne",
    "carte", "projet", "projets"
}


def extraire_mots(texte):
    texte = normaliser(texte or "")
    mots = re.findall(r"[a-z0-9]{3,}", texte)
    return set(mots) - MOTS_A_IGNORER


def extraire_concepts(texte):
    mots = extraire_mots(texte)
    concepts = set()

    for famille, termes in FAMILLES_CONCEPTS.items():
        if mots.intersection(termes):
            concepts.add(famille)

    return concepts


def proposer_associations(identifiant, limite=10):
    souvenirs = afficher_souvenirs(limite=500)

    cible = next(
        (s for s in souvenirs if s["id"] == identifiant),
        None
    )

    if not cible:
        return []

    texte_cible = " ".join([
        str(cible.get("domaine") or ""),
        str(cible.get("sujet") or ""),
        str(cible.get("contenu") or "")
    ])

    mots_cible = extraire_mots(texte_cible)
    concepts_cible = extraire_concepts(texte_cible)

    propositions = []

    for souvenir in souvenirs:
        if souvenir["id"] == identifiant:
            continue

        texte = " ".join([
            str(souvenir.get("domaine") or ""),
            str(souvenir.get("sujet") or ""),
            str(souvenir.get("contenu") or "")
        ])

        mots_autres = extraire_mots(texte)
        concepts_autres = extraire_concepts(texte)

        mots_communs = mots_cible.intersection(mots_autres)
        concepts_communs = concepts_cible.intersection(
            concepts_autres
        )

        if not mots_communs and not concepts_communs:
            continue

        score = 0
        raisons = []

        if mots_communs:
            score += min(30, len(mots_communs) * 10)
            raisons.append("similarite lexicale")

        if concepts_communs:
            score += min(60, len(concepts_communs) * 30)
            raisons.append("concepts communs")

        domaine_a = normaliser(cible.get("domaine") or "")
        domaine_b = normaliser(souvenir.get("domaine") or "")

        if domaine_a and domaine_a == domaine_b:
            score += 20
            raisons.append("meme domaine")

        score = min(score, 100)

        if score < 30:
            continue

        propositions.append({
            "id": souvenir["id"],
            "categorie": souvenir["categorie"],
            "domaine": souvenir["domaine"],
            "sujet": souvenir["sujet"],
            "contenu": souvenir["contenu"],
            "mots_communs": sorted(mots_communs),
            "concepts_communs": sorted(concepts_communs),
            "raisons": raisons,
            "score": score
        })

    propositions.sort(
        key=lambda x: x["score"],
        reverse=True
    )

    return propositions[:max(1, limite)]


def valider_association(
    id_a,
    id_b,
    relation="similarite",
    confirmer=False
):
    if not confirmer:
        return {"statut": "CONFIRMATION_REQUISE"}

    return creer_association(
        id_a,
        id_b,
        relation=relation,
        poids=1
    )


def afficher_liens(identifiant):
    return rechercher_associations(identifiant)
