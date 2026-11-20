from .moteur import (
    ajouter_souvenir,
    afficher_souvenirs,
    obtenir_souvenir,
    modifier_souvenir,
    supprimer_souvenir,
    rechercher_souvenirs,
    ajouter_conversation,
    rechercher_conversations
)


def retenir_personnel(texte):
    texte = str(texte).strip()

    if not texte:
        return "Le souvenir ne peut pas être vide."

    resultat = ajouter_souvenir(
        sujet="Souvenir personnel",
        contenu=texte,
        categorie="personnel",
        origine="ORION_DIALOGUE"
    )

    return resultat.get("message", "Opération terminée.")


def afficher_memoire_personnelle(limite=100):
    souvenirs = afficher_souvenirs(
        categorie="personnel",
        limite=limite
    )

    if not souvenirs:
        return "Ma mémoire personnelle est encore vide."

    lignes = ["MES SOUVENIRS PERSONNELS"]

    for souvenir in souvenirs:
        lignes.append(
            f"\nID : {souvenir['id']}"
            f"\nInformation : {souvenir['contenu']}"
            f"\nDate : {souvenir['date_creation']}"
        )

    return "\n".join(lignes)


def rechercher_memoire(question, limite=10):
    resultats = rechercher_souvenirs(question, limite)

    if not resultats:
        return "Je n'ai trouvé aucun souvenir correspondant."

    lignes = ["SOUVENIRS RETROUVÉS"]

    for souvenir in resultats:
        lignes.append(
            f"\nID : {souvenir['id']}"
            f"\nCatégorie : {souvenir['categorie']}"
            f"\nSujet : {souvenir['sujet']}"
            f"\nInformation : {souvenir['contenu']}"
            f"\nPertinence : {souvenir['score']}/100"
        )

    return "\n".join(lignes)


def modifier_memoire(
    identifiant,
    nouveau_sujet,
    nouveau_contenu,
    confirmer=False
):
    if not confirmer:
        return {"statut": "CONFIRMATION_REQUISE"}

    if obtenir_souvenir(identifiant) is None:
        return {"statut": "INTROUVABLE"}

    return modifier_souvenir(
        identifiant,
        nouveau_sujet,
        nouveau_contenu,
        confirmer=True
    )


def supprimer_memoire(identifiant, confirmer=False):
    return supprimer_souvenir(
        identifiant,
        confirmer=confirmer
    )


def memoriser_conversation(question, reponse):
    return ajouter_conversation(question, reponse)


def rechercher_conversation(question, limite=10):
    resultats = rechercher_conversations(question, limite)

    if not resultats:
        return "Aucune conversation correspondante."

    lignes = ["CONVERSATIONS RETROUVÉES"]

    for conversation in resultats:
        lignes.append(
            f"\nID : {conversation['id']}"
            f"\nQuestion : {conversation['question']}"
            f"\nRéponse : {conversation['reponse']}"
            f"\nDate : {conversation['date_creation']}"
            f"\nPertinence : {conversation['score']}/100"
        )

    return "\n".join(lignes)
