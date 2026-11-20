from modules.knowledge import rechercher
from modules.recherche.normalisation import normaliser_resultat


def rechercher_knowledge(question, limite=10):
    """
    Recherche dans la base SQLite et convertit
    les connaissances au format commun ORION.
    """

    if not isinstance(question, str):
        return []

    question = question.strip()

    if not question:
        return []

    resultats = rechercher(question)


    resultat_normalises = []

    for element in resultats[:limite]:

        resultat = normaliser_resultat(
            source_type="knowledge",
            titre=element.get("sujet", ""),
            contenu=element.get("contenu", ""),
            reference={
                "id": element.get("id"),
                "source": element.get("source")
            },
            domaine=element.get("domaine"),
            score=0,
            date=element.get("date_creation"),
            source_consultee=True
        )

        if resultat:
            resultat_normalises.append(resultat)

    return resultat_normalises
