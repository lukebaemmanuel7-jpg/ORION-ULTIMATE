from datetime import datetime


IDENTITE = {
    "nom": "ORION",
    "signification": "Organized Responsive Intelligent Operational Network",
    "nature": "Assistant numérique modulaire",
    "version": "1.0",
    "langue": "Français",
    "createur": "Emmanuel",
    "plateforme": "Android / Termux",
    "objectif": "Assistant personnel intelligent et évolutif"
}


CONNAISSANCES = {
    "sciences": [
        "Mathématiques", "Physique", "Chimie",
        "Astronomie", "Biologie"
    ],
    "informatique": [
        "Python", "Programmation",
        "Intelligence artificielle",
        "Bases de données", "Réseaux informatiques"
    ],
    "telecommunications": [
        "Antennes", "Transmission",
        "Fibre optique", "Réseaux mobiles",
        "Protocoles réseau"
    ],
    "electronique": [
        "Circuits électroniques", "Arduino",
        "ESP32", "Microcontrôleurs", "Capteurs"
    ],
    "ingenierie": [
        "Robotique éducative", "Automatisation",
        "Conception technique", "Simulation"
    ]
}


CAPACITES = {
    "conversation": "DISPONIBLE",
    "memoire": "PARTIELLE",
    "recherche_internet": "DISPONIBLE",
    "recherche_documentaire": "DISPONIBLE",
    "base_connaissances": "A CONSTRUIRE",
    "analyse_documents": "A CONSTRUIRE",
    "raisonnement_ia": "A INTEGRER",
    "reconnaissance_vocale": "PARTIELLE",
    "synthese_vocale": "DISPONIBLE",
    "vision_artificielle": "A INTEGRER",
    "automatisation": "A DEVELOPPER",
    "electronique": "A CONNECTER",
    "robotique": "A DEVELOPPER"
}


EQUIPEMENTS = {
    "ordinateurs": [],
    "serveurs": [],
    "telephones": [],
    "microcontroleurs": [],
    "capteurs": [],
    "appareils_connectes": []
}


REGLES = {
    "telechargement_executable": False,
    "acquisition_sans_controle": False,
    "acces_prive_sans_permission": False,
    "execution_sans_validation": False,
    "modification_silencieuse": False
}


def afficher_systeme():
    print("\n========== IDENTITE ORION ==========")

    for cle, valeur in IDENTITE.items():
        print(f"{cle} : {valeur}")

    print("\n========== CONNAISSANCES ==========")

    for categorie, sujets in CONNAISSANCES.items():
        print(f"\n{categorie.upper()}")

        for sujet in sujets:
            print(" -", sujet)

    print("\n========== CAPACITES ==========")

    for nom, statut in CAPACITES.items():
        print(f"{nom} : {statut}")

    print("\n========== EQUIPEMENTS ==========")

    for categorie, appareils in EQUIPEMENTS.items():
        print(categorie, ":", appareils or "Aucun enregistré")

    print("\n========== SECURITE ==========")

    for regle, valeur in REGLES.items():
        print(regle, ":", valeur)

    print("\nRapport :", datetime.now().strftime("%d/%m/%Y %H:%M"))


if __name__ == "__main__":
    afficher_systeme()
