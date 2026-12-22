from modules.documents.registre_documents import rechercher_passages
from modules.recherche.normalisation import normaliser_resultat


def rechercher_documents(question, limite=10):
    """
    Recherche dans les documents importés
    et convertit les passages au format commun ORION.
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

    passages = rechercher_passages(
        question,
        limite=limite
    )

    resultats_normalises = []

    for passage in passages:

        resultat = normaliser_resultat(
            source_type="document",
            titre=passage.get("nom", ""),
            contenu=passage.get("contenu", ""),
            reference={
                "id_passage": passage.get("id"),
                "document_id": passage.get("document_id"),
                "numero": passage.get("numero"),
                "nom": passage.get("nom"),
                "format": passage.get("format"),
                "chemin": passage.get("chemin")
            },
            domaine=passage.get("domaine"),
            score=passage.get("score", 0),
            date=passage.get("date_importation"),
            source_consultee=True
        )

        if resultat:
            resultats_normalises.append(resultat)

    return resultats_normalises
