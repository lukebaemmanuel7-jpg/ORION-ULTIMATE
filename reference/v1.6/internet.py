import time
import json
import re
import unicodedata
import urllib.request
import urllib.parse
import urllib.error
from modules.conversation.classement import classer_resultats


API_WIKIPEDIA = "https://fr.wikipedia.org/w/api.php"

USER_AGENT = "ORION-Assistant/1.0 (assistant documentaire)"

MAX_QUESTION = 200
MAX_RESULTATS = 3
MAX_EXTRAIT = 1200
TIMEOUT = 15

MOTS_VIDES = {
    "le", "la", "les", "un", "une", "des", "du", "de",
    "et", "ou", "a", "au", "aux", "en", "dans", "sur",
    "pour", "par", "avec", "est", "sont", "que", "qui",
    "quoi", "comment", "quel", "quelle", "quels",
    "quelles", "ce", "cette", "ces", "son", "sa",
    "ses", "mon", "ma", "mes", "je", "tu", "il",
    "elle", "nous", "vous", "ils", "elles",
    "explique", "expliquez", "donne", "donnez",
    "information", "informations"
}

# Filtrage élémentaire de contenus dangereux non nécessaires
# aux recherches documentaires générales.
TERMES_A_EXCLURE = {
    "kamikaze",
    "explosif",
    "explosifs",
    "munition",
    "munitions",
    "bombe",
    "bombes"
}


def normaliser(texte):
    texte = str(texte).lower()
    texte = unicodedata.normalize("NFD", texte)
    texte = "".join(
        caractere for caractere in texte
        if unicodedata.category(caractere) != "Mn"
    )
    return texte


def extraire_mots(texte):
    texte = normaliser(texte)
    mots = re.findall(r"[a-z0-9]+", texte)

    return {
        mot for mot in mots
        if len(mot) > 1 and mot not in MOTS_VIDES
    }


def calculer_pertinence(question, titre, extrait):
    mots_question = extraire_mots(question)

    if not mots_question:
        return 0

    mots_titre = extraire_mots(titre)
    mots_extrait = extraire_mots(extrait)

    question_normale = normaliser(question).strip()
    titre_normalise = normaliser(titre).strip()

    correspondances_titre = mots_question & mots_titre
    correspondances_extrait = mots_question & mots_extrait

    score = 0

    # Score de base.
    score += len(correspondances_titre) * 6
    score += len(correspondances_extrait)

    # Correspondance exacte avec le titre.
    if question_normale == titre_normalise:
        score += 30

    # Tous les mots recherchés sont dans le titre.
    if mots_question.issubset(mots_titre):
        score += 20

    # Expression recherchée présente dans le titre.
    if question_normale and question_normale in titre_normalise:
        score += 10

    # Récupération des mots dans leur ordre d'origine.
    mots_ordonnes = [
        mot for mot in re.findall(r"[a-z0-9]+", question_normale)
        if len(mot) > 1 and mot not in MOTS_VIDES
    ]

    # Les premiers termes ont davantage de poids.
    for position, mot in enumerate(mots_ordonnes):
        if mot in mots_titre:
            score += max(1, 12 - position * 4)

    # Priorité au premier terme distinctif dans le titre.
    if mots_ordonnes and mots_ordonnes[0] in mots_titre:
        score += 15

    return score

def extrait_securise(extrait):
    if not extrait:
        return "Aucun résumé disponible."

    texte_normalise = normaliser(extrait)

    for terme in TERMES_A_EXCLURE:
        if re.search(r"\b" + re.escape(terme) + r"\b", texte_normalise):
            return None

    extrait = re.sub(r"\s+", " ", extrait).strip()

    if len(extrait) <= MAX_EXTRAIT:
        return extrait

    # Éviter de couper au milieu d'une phrase.
    morceau = extrait[:MAX_EXTRAIT]
    derniere_phrase = max(
        morceau.rfind(". "),
        morceau.rfind("? "),
        morceau.rfind("! ")
    )

    if derniere_phrase > MAX_EXTRAIT // 2:
        morceau = morceau[:derniere_phrase + 1]
    else:
        derniere_espace = morceau.rfind(" ")
        if derniere_espace > 0:
            morceau = morceau[:derniere_espace] + "..."

    return morceau



def reformuler_recherche(question, sujet=None):
    """Reformule les questions de suivi en recherches spécialisées."""

    question_originale = str(question or "").strip()
    sujet = str(sujet or "").strip(" .?!")

    if not question_originale or not sujet:
        return question_originale

    texte = normaliser(question_originale)
    texte = re.sub(r"[^a-z0-9 ]+", " ", texte)
    texte = re.sub(r"\s+", " ", texte).strip()

    sujet_normalise = normaliser(sujet)
    sujet_normalise = re.sub(r"[^a-z0-9 ]+", " ", sujet_normalise)
    sujet_normalise = re.sub(r"\s+", " ", sujet_normalise).strip()

    # Retirer le sujet déjà ajouté par brain.py.
    if sujet_normalise and texte.endswith(" " + sujet_normalise):
        texte = texte[:-len(sujet_normalise)].strip()

    regles = [
        (
            r"^(explique davantage|explique plus|developpe|continue|explication detaillee)$",
            f"fonctionnement principes techniques {sujet}"
        ),
        (
            r"^(donne moi un exemple|un exemple|des exemples|exemples)$",
            f"exemples applications pratiques projets {sujet}"
        ),
        (
            r"^(quels sont les avantages|quels avantages|les avantages|avantages)$",
            f"avantages points forts atouts {sujet}"
        ),
        (
            r"^(et les inconvenients|quels sont les inconvenients|les inconvenients|inconvenients)$",
            f"inconvenients limites defauts {sujet}"
        ),
        (
            r"^(comment ca fonctionne|comment fonctionne t il|comment ca marche|fonctionnement)$",
            f"principe fonctionnement technique {sujet}"
        ),
        (
            r"^(applications|applications pratiques)$",
            f"applications pratiques utilisations {sujet}"
        ),
    ]

    for motif, requete in regles:
        if re.fullmatch(motif, texte):
            return requete

    return question_originale


def _rechercher_sans_cache(question, sujet=None, mode="texte"):
    if not isinstance(question, str):
        return "La recherche doit être formulée sous forme de texte."

    question = question.strip()
    if not question:
        return "Que dois-je rechercher ?"

    question = reformuler_recherche(question, sujet)

    if len(question) > MAX_QUESTION:
        return (
            "La recherche est trop longue. "
            f"Limite : {MAX_QUESTION} caractères."
        )

    if not extraire_mots(question):
        return "La recherche ne contient pas suffisamment de mots utiles."

    print("\nORION : Recherche intelligente en cours...\n")

    variantes = [question]

    candidats = {}

    try:
        for variante in variantes:
            parametres = {
                "action": "query",
                "generator": "search",
                "gsrsearch": variante,
                "gsrlimit": 6,
                "prop": "extracts|info",
                "exintro": 1,
                "explaintext": 1,
                "exchars": 5000,
                "inprop": "url",
                "format": "json",
                "formatversion": 2,
                "utf8": 1,
            }

            adresse = API_WIKIPEDIA + "?" + urllib.parse.urlencode(parametres)

            requete = urllib.request.Request(
                adresse,
                headers={
                    "User-Agent": USER_AGENT,
                    "Accept": "application/json",
                },
            )

            with urllib.request.urlopen(requete, timeout=TIMEOUT) as reponse:
                donnees = json.loads(reponse.read().decode("utf-8"))

            pages = donnees.get("query", {}).get("pages", [])
            if isinstance(pages, dict):
                pages = list(pages.values())

            for page in pages:
                titre = page.get("title", "Sans titre")
                extrait = extrait_securise(page.get("extract", ""))

                if not extrait or not extrait.strip():
                    continue

                cle = normaliser(titre)
                score = calculer_pertinence(question, titre, extrait)

                if score <= 0:
                    continue

                lien = page.get("fullurl") or (
                    "https://fr.wikipedia.org/wiki/"
                    + urllib.parse.quote(titre.replace(" ", "_"))
                )

                candidat = {
                    "titre": titre,
                    "extrait": extrait,
                    "lien": lien,
                    "pageid": page.get("pageid"),
                    "score": score,
                    "index": page.get("index", 9999),
                }

                if cle not in candidats or score > candidats[cle]["score"]:
                    candidats[cle] = candidat

        resultats = classer_resultats(
            question,
            list(candidats.values()),
            limite=MAX_RESULTATS,
        )

        seuil = 15
        resultats = [
            r for r in resultats
            if r.get("score_classement", 0) >= seuil
        ]



        if not resultats:
            return (
                "Je n'ai pas trouvé de résultat suffisamment "
                "pertinent et exploitable."
            )

        if mode == "structure":
            return resultats

        affichage = []
        for numero, resultat in enumerate(resultats, start=1):
            affichage.append(
                f"RÉSULTAT {numero}\n"
                f"TITRE : {resultat['titre']}\n"
                f"PERTINENCE : {resultat['score_classement']}\n"
                f"INFORMATION : {resultat['extrait']}\n"
                f"SOURCE : {resultat['lien']}"
            )

        return "\n\n".join(affichage)

    except urllib.error.HTTPError as erreur:
        return (
            "Le serveur de recherche a refusé la requête "
            f"(code HTTP {erreur.code})."
        )
    except urllib.error.URLError:
        return "Recherche impossible. Vérifie ta connexion Internet."
    except TimeoutError:
        return "La recherche a dépassé le délai autorisé."
    except json.JSONDecodeError:
        return "Le serveur a renvoyé une réponse illisible."
    except Exception as erreur:
        return (
            "Une erreur inattendue est survenue pendant la recherche : "
            f"{type(erreur).__name__}."
        )


if __name__ == "__main__":
    question = input("Que dois-je rechercher ? ")
    print("\nORION :\n")
    print(rechercher(question))



# Protection réseau ORION : cache et limitation des requêtes.

_CACHE_RECHERCHE = {}
_DERNIERE_REQUETE = 0.0
_BLOCAGE_JUSQUA = 0.0


def _obtenir_resultats_bruts(question, sujet=None):
    """
    Gestion commune du cache et des protections réseau.
    Retourne une liste structurée ou un message d'erreur.
    """

    global _DERNIERE_REQUETE, _BLOCAGE_JUSQUA

    cle = (
        normaliser(str(question)),
        normaliser(str(sujet or ""))
    )

    maintenant = time.monotonic()

    if maintenant < _BLOCAGE_JUSQUA:
        return (
            "La recherche est temporairement en pause après une "
            "limitation du serveur. Réessaie dans une minute."
        )

    entree = _CACHE_RECHERCHE.get(cle)

    if entree and maintenant - entree[0] < 600:
        return entree[1]

    attente = 2.0 - (maintenant - _DERNIERE_REQUETE)

    if attente > 0:
        time.sleep(attente)

    _DERNIERE_REQUETE = time.monotonic()

    resultat = _rechercher_sans_cache(
        question,
        sujet,
        mode="structure"
    )

    if not isinstance(resultat, list):
        texte_erreur = str(resultat)

        if (
            "429" in texte_erreur
            and (
                "HTTP" in texte_erreur
                or "refusé" in texte_erreur.lower()
            )
        ):
            _BLOCAGE_JUSQUA = time.monotonic() + 60

        return resultat

    if resultat:
        _CACHE_RECHERCHE[cle] = (
            time.monotonic(),
            resultat
        )

    return resultat


def rechercher(question, sujet=None):
    """
    Recherche classique : retourne les résultats sous forme de texte.
    """

    resultats = _obtenir_resultats_bruts(question, sujet)

    if not isinstance(resultats, list):
        return str(resultats)

    affichage = []

    for numero, resultat in enumerate(resultats, start=1):
        affichage.append(
            f"RÉSULTAT {numero}\n"
            f"TITRE : {resultat['titre']}\n"
            f"PERTINENCE : {resultat['score_classement']}\n"
            f"INFORMATION : {resultat['extrait']}\n"
            f"SOURCE : {resultat['lien']}"
        )

    if not affichage:
        return "Je n'ai pas trouvé de résultat suffisamment pertinent et exploitable."

    return "\n\n".join(affichage)


def rechercher_resultats(question, sujet=None):
    """
    Recherche structurée compatible avec le moteur hybride ORION.
    """

    resultats = _obtenir_resultats_bruts(question, sujet)

    if not isinstance(resultats, list):
        raise RuntimeError(str(resultats))

    from modules.recherche.normalisation import normaliser_resultat
    from recherche_sources import identifier_categorie

    domaine = identifier_categorie(question)
    resultats_normalises = []

    for resultat in resultats:
        element = normaliser_resultat(
            source_type="internet",
            titre=resultat.get("titre", ""),
            contenu=resultat.get("extrait", ""),
            url=resultat.get("lien"),
            reference={
                "pageid": resultat.get("pageid")
            },
            domaine=domaine,
            score=resultat.get("score_classement", 0),
            date=None,
            source_consultee=True
        )

        if element:
            resultats_normalises.append(element)

    return resultats_normalises
