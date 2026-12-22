from modules.conversation.classement import extraire_mots


def classer_resultats_hybrides(question, resultats, limite=None):
    """
    Classe les résultats de plusieurs sources sans perdre
    les résultats valides à cause d'une faible pertinence lexicale.
    """

    if not isinstance(resultats, list):
        return []

    mots_question = (
        extraire_mots(question)
        if isinstance(question, str)
        else set()
    )

    prepares = []

    for position, resultat in enumerate(resultats):

        if not isinstance(resultat, dict):
            continue

        contenu = str(resultat.get("contenu", "")).strip()

        if not contenu:
            continue

        titre = str(resultat.get("titre", ""))

        score = 0.0

        if mots_question:
            mots_titre = extraire_mots(titre)
            mots_contenu = extraire_mots(contenu)

            correspondances_titre = mots_question & mots_titre
            correspondances_contenu = mots_question & mots_contenu

            couverture_titre = (
                len(correspondances_titre) / len(mots_question)
            )

            couverture_contenu = (
                len(correspondances_contenu) / len(mots_question)
            )

            score = (
                len(correspondances_titre) * 10
                + len(correspondances_contenu) * 2
                + couverture_titre * 40
                + couverture_contenu * 20
            )

        copie = dict(resultat)
        copie["score_pertinence"] = round(score, 2)

        prepares.append((score, position, copie))

    prepares.sort(key=lambda element: (-element[0], element[1]))

    classes = [element[2] for element in prepares]

    if limite is not None:
        try:
            limite = max(0, int(limite))
            classes = classes[:limite]
        except (TypeError, ValueError):
            pass

    return classes
