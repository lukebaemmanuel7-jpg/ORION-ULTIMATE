from sources import rechercher_sources


MOTS_CLES = {
    "telecommunications": [
        "telecommunication", "telecommunications",
        "antenne", "reseau mobile", "radio",
        "fibre optique", "5g", "4g"
    ],
    "informatique": [
        "informatique", "ordinateur", "python",
        "programmation", "logiciel", "javascript"
    ],
    "electronique": [
        "electronique", "arduino", "circuit",
        "composant", "microcontroleur"
    ],
    "sciences": [
        "science", "astronomie", "espace",
        "physique", "recherche"
    ],
    "encyclopedie": [
        "histoire", "culture", "geographie",
        "definition", "encyclopedie"
    ]
}


def identifier_categorie(question):
    question = question.lower()
    scores = {}

    for categorie, mots in MOTS_CLES.items():
        scores[categorie] = sum(
            1 for mot in mots if mot in question
        )

    meilleure = max(scores, key=scores.get)

    if scores[meilleure] == 0:
        return None

    return meilleure


def rechercher_documentation(question):
    categorie = identifier_categorie(question)

    if categorie is None:
        return "ORION : Je ne reconnais pas encore ce domaine."

    sources = rechercher_sources(categorie)

    if not sources:
        return "ORION : Aucune source correspondante."

    resultat = [
        f"ORION : Domaine identifié : {categorie.upper()}",
        "",
        "Sources documentaires disponibles :"
    ]

    for source in sources:
        resultat.append(
            f"- {source['nom']} : {source['url']}"
        )

    return "\n".join(resultat)


if __name__ == "__main__":
    while True:
        question = input("\nSujet à rechercher (quitter pour arrêter) : ")

        if question.lower().strip() == "quitter":
            break

        print("\n" + rechercher_documentation(question))
