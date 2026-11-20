from datetime import datetime, timezone


SOURCES_AUTORISEES = {
    "knowledge",
    "document",
    "internet"
}


def normaliser_resultat(
    source_type,
    titre,
    contenu,
    url=None,
    reference=None,
    domaine=None,
    score=0,
    date=None,
    source_consultee=True
):
    """
    Convertit un résultat en structure commune ORION.
    """

    if source_type not in SOURCES_AUTORISEES:
        raise ValueError("Type de source non reconnu.")

    titre = str(titre or "").strip()
    contenu = str(contenu or "").strip()

    if not contenu:
        return None

    try:
        score = float(score)
    except (TypeError, ValueError):
        score = 0.0

    return {
        "source_type": source_type,
        "titre": titre,
        "contenu": contenu,
        "url": str(url).strip() if url else None,
        "reference": reference,
        "domaine": str(domaine).strip() if domaine else None,
        "score": score,
        "date": date,
        "source_consultee": bool(source_consultee)
    }


def normaliser_liste(resultats):
    """
    Nettoie une liste de résultats déjà normalisés.
    """

    if not isinstance(resultats, (list, tuple)):
        return []

    return [
        resultat
        for resultat in resultats
        if isinstance(resultat, dict)
        and resultat.get("source_type") in SOURCES_AUTORISEES
        and str(resultat.get("contenu", "")).strip()
    ]
