import re
import unicodedata


MOTS_VIDES = {
    "le", "la", "les", "un", "une", "des", "du", "de",
    "et", "ou", "a", "au", "aux", "en", "dans", "sur",
    "pour", "par", "avec", "est", "sont", "que", "qui",
    "quoi", "comment", "quel", "quelle", "quels", "quelles",
    "ce", "cette", "ces", "son", "sa", "ses", "mon", "ma",
    "mes", "je", "tu", "il", "elle", "nous", "vous", "ils",
    "elles", "explique", "expliquez", "donne", "donnez",
    "information", "informations",

    # Prépositions et mots de liaison
    "sous", "entre", "vers", "chez", "depuis",
    "contre", "sans", "apres", "avant", "pendant",
    "donc", "car", "mais", "comme", "ainsi", "dont",

    # Verbes et termes grammaticaux courants
    "etre", "avoir", "faire", "utilise", "utilisee",
    "utilisent", "permet", "permettent", "peut", "peuvent",

    # Adverbes et termes génériques
    "principalement", "notamment", "egalement",
    "aussi", "plus", "moins", "tres", "souvent"
}


def normaliser(texte):
    texte = str(texte or "").lower()
    texte = unicodedata.normalize("NFD", texte)
    return "".join(
        caractere for caractere in texte
        if unicodedata.category(caractere) != "Mn"
    )


def extraire_mots(texte):
    mots = re.findall(r"[a-z0-9]+", normaliser(texte))
    return {
        mot for mot in mots
        if len(mot) > 1 and mot not in MOTS_VIDES
    }


def similarite(titre_a, titre_b):
    mots_a = extraire_mots(titre_a)
    mots_b = extraire_mots(titre_b)

    if not mots_a or not mots_b:
        return 0.0

    return len(mots_a & mots_b) / min(len(mots_a), len(mots_b))


def classer_resultats(question, candidats, limite=3):
    if not isinstance(candidats, list):
        return []

    try:
        limite = max(1, int(limite))
    except (TypeError, ValueError):
        limite = 3

    mots_question = extraire_mots(question)

    if not mots_question:
        return []

    prepares = []

    for position, candidat in enumerate(candidats):
        if not isinstance(candidat, dict):
            continue

        titre = str(candidat.get("titre", ""))
        extrait = str(candidat.get("extrait", ""))

        try:
            score_initial = float(candidat.get("score", 0))
        except (TypeError, ValueError):
            score_initial = 0

        mots_titre = extraire_mots(titre)
        mots_extrait = extraire_mots(extrait)

        correspondances_titre = mots_question & mots_titre
        correspondances_extrait = mots_question & mots_extrait

        couverture_titre = (
            len(correspondances_titre) / len(mots_question)
        )

        couverture_contenu = (
            len(correspondances_extrait) / len(mots_question)
        )

        score_final = (
            score_initial
            + len(correspondances_titre) * 10
            + len(correspondances_extrait) * 2
            + couverture_titre * 20
            + couverture_contenu * 10
        )

        copie = dict(candidat)
        copie["score_classement"] = round(score_final, 2)
        copie["_position_initiale"] = position

        prepares.append(copie)

    prepares.sort(
        key=lambda resultat: (
            -resultat["score_classement"],
            resultat.get("index", 9999),
            resultat["_position_initiale"]
        )
    )

    selection = []

    for candidat in prepares:
        titre = candidat.get("titre", "")

        doublon = any(
            similarite(titre, deja.get("titre", "")) >= 0.80
            for deja in selection
        )

        if doublon:
            continue

        selection.append(candidat)

        if len(selection) >= limite:
            break

    for resultat in selection:
        resultat.pop("_position_initiale", None)

    return selection
