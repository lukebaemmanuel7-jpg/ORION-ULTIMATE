from pathlib import Path
from urllib.parse import urlparse

EXTENSIONS_AUTORISEES = {
    ".pdf", ".txt", ".md", ".html", ".htm",
    ".csv", ".json"
}

EXTENSIONS_BLOQUEES = {
    ".exe", ".apk", ".bat", ".cmd", ".sh",
    ".py", ".js", ".jar", ".msi", ".dll",
    ".so", ".zip", ".rar", ".7z"
}

DOMAINES_FIABLES = {
    "wikipedia.org",
    "britannica.com",
    "nasa.gov",
    "who.int",
    "ietf.org",
    "python.org",
    "developer.mozilla.org"
}


def domaine_fiable(url):
    try:
        domaine = urlparse(url).hostname
        if not domaine:
            return False

        domaine = domaine.lower()

        return any(
            domaine == autorise or domaine.endswith("." + autorise)
            for autorise in DOMAINES_FIABLES
        )
    except Exception:
        return False


def classifier_acquisition(url, nom_fichier, categorie="generale"):
    extension = Path(nom_fichier).suffix.lower()

    if extension in EXTENSIONS_BLOQUEES:
        return {
            "niveau": "BLOQUE",
            "autorisation": False,
            "raison": "Type de fichier interdit."
        }

    if extension not in EXTENSIONS_AUTORISEES:
        return {
            "niveau": "BLOQUE",
            "autorisation": False,
            "raison": "Format de fichier non reconnu."
        }

    try:
        adresse = urlparse(url)
        if adresse.scheme != "https" or not adresse.hostname:
            raise ValueError
    except Exception:
        return {
            "niveau": "BLOQUE",
            "autorisation": False,
            "raison": "Adresse HTTPS invalide."
        }

    if not domaine_fiable(url):
        return {
            "niveau": "BLOQUE",
            "autorisation": False,
            "raison": "Source non vérifiée."
        }

    categorie = categorie.lower().strip()

    categories_sensibles = {
        "sante", "juridique", "finance",
        "securite", "donnees_personnelles"
    }

    if categorie in categories_sensibles:
        return {
            "niveau": "ELEVE",
            "autorisation": False,
            "raison": "Ton accord est obligatoire."
        }

    categories_techniques = {
        "electronique", "informatique",
        "telecommunications", "programmation"
    }

    if categorie in categories_techniques:
        return {
            "niveau": "MOYEN",
            "autorisation": True,
            "raison": "Documentation technique provenant d'une source fiable."
        }

    return {
        "niveau": "FAIBLE",
        "autorisation": True,
        "raison": "Source fiable et contenu général."
    }


def demander_autorisation(resultat):
    if resultat["niveau"] == "BLOQUE":
        print("ORION : Acquisition bloquée.")
        print("Motif :", resultat["raison"])
        return False

    if resultat["niveau"] != "ELEVE":
        return resultat["autorisation"]

    print("\nORION : Cette acquisition nécessite ton autorisation.")
    print("Motif :", resultat["raison"])

    reponse = input("Autorises-tu cette acquisition ? (oui/non) : ")
    reponse = reponse.strip().lower()

    if reponse in {"oui", "o"}:
        print("ORION : Autorisation accordée pour cette demande.")
        return True

    print("ORION : Acquisition refusée.")
    return False
