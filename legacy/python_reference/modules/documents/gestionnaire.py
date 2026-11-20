from modules.documents.importateur import importer_document
from modules.documents.registre_documents import (
    rechercher_passages,
    lister_documents,
    statistiques,
    supprimer_document
)


def importer(chemin):
    return importer_document(chemin)


def rechercher(question, limite=10):
    return rechercher_passages(question, limite)


def afficher_documents():
    return lister_documents()


def afficher_statistiques():
    return statistiques()


def supprimer(identifiant):
    return supprimer_document(int(identifiant))


def afficher_resultats(question):
    resultats = rechercher(question)

    if not resultats:
        return "ORION : Aucun passage correspondant trouvé."

    lignes = ["ORION : Voici les passages retrouvés :"]

    for resultat in resultats:
        lignes.append(
            f"\nDocument : {resultat['nom']}"
            f"\nPassage : {resultat['numero']}"
            f"\nContenu : {resultat['contenu']}"
        )

    return "\n".join(lignes)


if __name__ == "__main__":
    print("=== ORION : GESTION DOCUMENTAIRE ===")
    print("Commandes : importer, rechercher, liste, stats, supprimer, quitter")

    while True:
        commande = input("\nORION DOC > ").strip()

        if commande.lower() == "quitter":
            print("Gestionnaire fermé.")
            break

        elif commande.lower().startswith("importer "):
            chemin = commande[9:].strip().strip('"')
            print(importer(chemin))

        elif commande.lower().startswith("rechercher "):
            question = commande[11:].strip()
            print(afficher_resultats(question))

        elif commande.lower() == "liste":
            for document in afficher_documents():
                print(
                    f"ID : {document['id']} | "
                    f"Nom : {document['nom']} | "
                    f"Statut : {document['statut']}"
                )

        elif commande.lower() == "stats":
            print(afficher_statistiques())

        elif commande.lower().startswith("supprimer "):
            identifiant = commande[10:].strip()

            try:
                print(
                    "Document supprimé."
                    if supprimer(identifiant)
                    else "Document introuvable."
                )
            except ValueError:
                print("Identifiant invalide.")

        else:
            print("Commande inconnue.")
