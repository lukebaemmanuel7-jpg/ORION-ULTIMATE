import re

from .moteur import (
    afficher_souvenirs,
    creer_association,
    rechercher_associations
)
from .securite import normaliser


ONTOLOGIE = {
    "programmation": {
        "programmation", "programmable", "programme",
        "programmer", "code", "codage", "python",
        "algorithme", "langage"
    },
    "electronique": {
        "electronique", "circuit", "composant",
        "arduino", "microcontroleur"
    },
    "telecommunications": {
        "telecommunication", "telecommunications",
        "fibre", "optique", "transmission",
        "signal", "communication"
    },
    "informatique": {
        "informatique", "ordinateur", "logiciel",
        "python", "algorithme"
    }
}


def extraire_mots(texte):
    texte = normaliser(texte or "")
    return set(re.findall(r"[a-z0-9]{3,}", texte))


def extraire_concepts(texte):
    mots = extraire_mots(texte)

    return {
        nom for nom, termes in ONTOLOGIE.items()
        if mots.intersection(termes)
    }


def analyser_relation(a, b):
    texte_a = " ".join([
        str(a.get("domaine") or ""),
        str(a.get("sujet") or ""),
        str(a.get("contenu") or "")
    ])

    texte_b = " ".join([
        str(b.get("domaine") or ""),
        str(b.get("sujet") or ""),
        str(b.get("contenu") or "")
    ])

    concepts_a = extraire_concepts(texte_a)
    concepts_b = extraire_concepts(texte_b)

    communs = concepts_a.intersection(concepts_b)

    domaine_a = normaliser(str(a.get("domaine") or ""))
    domaine_b = normaliser(str(b.get("domaine") or ""))

    resultat = []

    if communs:
        resultat.append({
            "relation": "similarite",
            "score": 60,
            "preuve": "Concepts communs : " + ", ".join(sorted(communs))
        })

    programmation_electronique = (
        ("programmation" in concepts_a and "electronique" in concepts_b)
        or
        ("electronique" in concepts_a and "programmation" in concepts_b)
    )

    if programmation_electronique:
        resultat.append({
            "relation": "complementarite_potentielle",
            "score": 55,
            "preuve": "La programmation peut être utilisée dans des projets électroniques."
        })

    if domaine_a and domaine_a == domaine_b and communs:
        resultat.append({
            "relation": "meme_domaine",
            "score": 70,
            "preuve": "Les deux connaissances appartiennent au même domaine."
        })

    return resultat


def proposer_relations(identifiant, limite=10):
    souvenirs = afficher_souvenirs(limite=500)

    cible = next(
        (s for s in souvenirs if s["id"] == identifiant),
        None
    )

    if not cible or cible.get("categorie") != "technique":
        return []

    propositions = []

    for autre in souvenirs:
        if autre["id"] == identifiant:
            continue

        if autre.get("categorie") != "technique":
            continue

        for relation in analyser_relation(cible, autre):
            propositions.append({
                "id_source": identifiant,
                "id_cible": autre["id"],
                "sujet_source": cible["sujet"],
                "sujet_cible": autre["sujet"],
                **relation
            })

    propositions.sort(
        key=lambda x: x["score"],
        reverse=True
    )

    return propositions[:limite]


def valider_relation(
    id_source,
    id_cible,
    relation,
    confirmer=False
):
    types_autorises = {
        "similarite",
        "complementarite_potentielle",
        "meme_domaine",
        "application",
        "hierarchie",
        "dependance"
    }

    if relation not in types_autorises:
        return {"statut": "TYPE_NON_AUTORISE"}

    if not confirmer:
        return {"statut": "CONFIRMATION_REQUISE"}

    return creer_association(
        id_source,
        id_cible,
        relation=relation,
        poids=1
    )


def afficher_relations(identifiant):
    return rechercher_associations(identifiant)
