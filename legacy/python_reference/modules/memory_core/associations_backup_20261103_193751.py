import re

from .moteur import (
    afficher_souvenirs,
    creer_association,
    rechercher_associations
)
from .securite import normaliser


MOTS_A_IGNORER = {
    "orion", "souvenir", "personnel", "assistant",
    "information", "donnee", "donnees", "systeme",
    "chose", "faire", "etre", "avoir", "dans",
    "avec", "pour", "plus", "cette", "cela",
    "tout", "tous", "leur", "leurs", "comme",
    "mais", "donc", "ainsi", "test", "interne"
}


def mots_significatifs(texte):
    texte = normaliser(texte or "")
    mots = re.findall(r"[a-z0-9]{3,}", texte)

    return {
        mot for mot in mots
        if mot not in MOTS_A_IGNORER
    }


def proposer_associations(identifiant, limite=10):
    souvenirs = afficher_souvenirs(limite=500)

    cible = next(
        (s for s in souvenirs if s["id"] == identifiant),
        None
    )

    if not cible:
        return []

    texte_cible = (
        cible["domaine"] + " " +
        cible["sujet"] + " " +
        cible["contenu"]
    )

    mots_cible = mots_significatifs(texte_cible)

    if not mots_cible:
        return []

    propositions = []

    for souvenir in souvenirs:
        if souvenir["id"] == identifiant:
            continue

        texte = (
            souvenir["domaine"] + " " +
            souvenir["sujet"] + " " +
            souvenir["contenu"]
        )

        mots_autres = mots_significatifs(texte)
        communs = mots_cible.intersection(mots_autres)

        if len(communs) < 2:
            continue

        couverture = len(communs) / len(mots_cible)
        precision = len(communs) / max(1, len(mots_autres))

        score = (
            couverture * 50 +
            precision * 50
        )

        domaine_a = normaliser(cible["domaine"])
        domaine_b = normaliser(souvenir["domaine"])

        if domaine_a and domaine_a == domaine_b:
            score += 15

        score = round(min(score, 100), 2)

        if score < 35:
            continue

        propositions.append({
            "id": souvenir["id"],
            "categorie": souvenir["categorie"],
            "domaine": souvenir["domaine"],
            "sujet": souvenir["sujet"],
            "contenu": souvenir["contenu"],
            "mots_communs": sorted(communs),
            "score": score
        })

    propositions.sort(
        key=lambda x: x["score"],
        reverse=True
    )

    return propositions[:limite]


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
