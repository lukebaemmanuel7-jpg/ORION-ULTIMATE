from internet import rechercher_resultats


def rechercher_internet(question, limite=10):
    """
    Recherche sur Internet et retourne des résultats
    normalisés compatibles avec ORION.
    """

    if not isinstance(question, str):
        return []

    question = question.strip()

    if not question:
        return []

    try:
        limite = int(limite)
    except (TypeError, ValueError):
        limite = 10

    limite = max(1, min(limite, 50))

    resultats = rechercher_resultats(question)

    return resultats[:limite]
