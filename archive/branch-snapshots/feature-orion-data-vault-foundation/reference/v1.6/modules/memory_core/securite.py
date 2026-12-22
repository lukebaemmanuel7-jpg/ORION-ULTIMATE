import hashlib
import re
import unicodedata


def normaliser(texte):
    texte = str(texte or "").lower().strip()
    texte = unicodedata.normalize("NFD", texte)

    texte = "".join(
        caractere
        for caractere in texte
        if unicodedata.category(caractere) != "Mn"
    )

    return re.sub(r"\s+", " ", texte)


def empreinte(texte):
    contenu = normaliser(texte)
    return hashlib.sha256(
        contenu.encode("utf-8")
    ).hexdigest()


def extraire_mots(texte):
    mots = set(normaliser(texte).split())

    mots_vides = {
        "le", "la", "les", "un", "une", "des",
        "de", "du", "dans", "pour", "avec",
        "et", "ou", "est", "sont", "que",
        "qui", "quoi", "comment", "pourquoi",
        "je", "tu", "il", "elle", "nous",
        "vous", "ils", "elles", "mon", "ma",
        "mes", "ton", "ta", "tes", "ce", "cette",
        "ces", "sur", "au", "aux", "en"
    }

    return {
        mot for mot in mots
        if len(mot) > 2 and mot not in mots_vides
    }
