from modules.documents.registre_documents import rechercher_passages

SCORE_MINIMUM = 15
MAX_RESULTATS = 3
MAX_CARACTERES = 1800


def repondre(question):
    question = str(question).strip()

    if len(question) < 3:
        return "Précise ta question pour que je puisse consulter mes documents."

    resultats = rechercher_passages(question, MAX_RESULTATS)

    pertinents = [
        resultat for resultat in resultats
        if resultat.get("score", 0) >= SCORE_MINIMUM
    ]

    if not pertinents:
        return (
            "Je n'ai pas trouvé suffisamment d'informations pertinentes "
            "dans mes documents pour répondre avec fiabilité."
        )

    lignes = [
        "Voici les informations retrouvées dans ma base documentaire :"
    ]

    total = 0

    for resultat in pertinents:
        contenu = resultat.get("contenu", "").strip()

        if not contenu:
            continue

        disponible = MAX_CARACTERES - total

        if disponible <= 0:
            break

        contenu = contenu[:disponible]
        total += len(contenu)

        lignes.append(
            f"\nDOCUMENT : {resultat.get('nom', 'Inconnu')}"
            f"\nDOMAINE : {resultat.get('domaine', 'Non classé')}"
            f"\nPASSAGE : {resultat.get('numero', '?')}"
            f"\nPERTINENCE : {resultat.get('score', 0)}"
            f"\nINFORMATIONS :\n{contenu}"
        )

    if total == 0:
        return "Les passages retrouvés ne contiennent aucune information exploitable."

    lignes.append(
        "\nNote : ces informations proviennent des documents locaux "
        "d'ORION. Elles ne constituent pas une vérification indépendante."
    )

    return "\n".join(lignes)
