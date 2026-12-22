from pathlib import Path
from urllib.parse import urlparse

# Types de fichiers autorisés pour la documentation
EXTENSIONS_AUTORISEES = {
    ".pdf", ".txt", ".md", ".html", ".htm",
    ".csv", ".json"
}

# Types de fichiers toujours bloqués
EXTENSIONS_BLOQUEES = {
    ".exe", ".apk", ".bat", ".cmd", ".sh",
    ".py", ".js", ".jar", ".msi", ".dll",
    ".so", ".zip", ".rar", ".7z"
}

# Sources de référence initialement autorisées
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

    if not url.startswith("https://"):
        return {
            "niveau": "BLOQUE",
            "autorisation": False,
            "raison": "Connexion HTTPS obligatoire."
        }

    if not domaine_fiable(url):
        return {
            "niveau": "ELEVE",
            "autorisation": False,
            "raison": "Source non vérifiée : autorisation nécessaire."
        }

    categories_sensibles = {
        "sante", "juridique", "finance",
        "securite", "donnees_personnelles"
    }

    if categorie.lower() in categories_sensibles:
        return {
            "niveau": "ELEVE",
            "autorisation": False,
            "raison": "Cette catégorie nécessite ton autorisation."
        }

    categories_techniques = {
        "electronique", "informatique",
        "telecommunications", "programmation"
    }

    if categorie.lower() in categories_techniques:
        return {
            "niveau": "MOYEN",
            "autorisation": True,
            "raison": "Source fiable et documentation technique."
        }

    return {
        "niveau": "FAIBLE",
        "autorisation": True,
        "raison": "Source fiable et contenu général."
    }
