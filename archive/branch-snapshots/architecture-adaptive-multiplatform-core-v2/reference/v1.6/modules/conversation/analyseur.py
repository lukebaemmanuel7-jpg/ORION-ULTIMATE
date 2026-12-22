from modules.conversation.intentions import comprendre


CHAMPS_REQUIS = {
    "documents": ["contenu"],
    "recherche_web": ["contenu"],
    "recherche_sources": ["contenu"],
    "connaissances_recherche": ["contenu"],
    "retenir": ["contenu"],
    "supprimer_souvenir": ["contenu"],
    "apprendre": ["domaine", "sujet", "information"]
}


def analyser(message):
    """Analyse une demande et prépare ses informations utiles."""

    resultat = comprendre(message)

    intention = resultat["intention"]
    parametres = resultat["parametres"].copy()

    analyse = {
        "intention": intention,
        "confiance": resultat["confiance"],
        "message_original": resultat["texte_original"],
        "message_normalise": resultat["texte_normalise"],
        "parametres": parametres,
        "champs_manquants": [],
        "clarification_requise": resultat["clarification"],
        "statut": "INCONNU"
    }

    if intention == "inconnu":
        analyse["statut"] = "NON_COMPRIS"
        analyse["clarification_requise"] = True
        return analyse

    # Répartition des informations partielles d'apprentissage.
    if intention == "apprendre":
        parties = parametres.get("parties", [])

        champs = ["domaine", "sujet", "information"]

        for index, champ in enumerate(champs):
            if index < len(parties):
                valeur = str(parties[index]).strip()

                if valeur:
                    parametres[champ] = valeur

        analyse["parametres"] = parametres

    champs_requis = CHAMPS_REQUIS.get(intention, [])

    for champ in champs_requis:
        valeur = parametres.get(champ)

        if valeur is None or not str(valeur).strip():
            analyse["champs_manquants"].append(champ)

    if analyse["champs_manquants"]:
        analyse["clarification_requise"] = True
        analyse["statut"] = "INFORMATIONS_MANQUANTES"

    elif analyse["clarification_requise"]:
        analyse["statut"] = "CLARIFICATION_NECESSAIRE"

    elif resultat["confiance"] < 0.75:
        analyse["clarification_requise"] = True
        analyse["statut"] = "CONFIANCE_INSUFFISANTE"

    else:
        analyse["statut"] = "ANALYSE_TERMINEE"

    return analyse
