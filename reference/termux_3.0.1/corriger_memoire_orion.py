import os
import re
import shutil
import py_compile
from datetime import datetime

FICHIER = "modules/memory_core/moteur.py"

with open(FICHIER, "r", encoding="utf-8") as f:
    source = f.read()

def remplacer(source, debut, fin, nouveau):
    if debut not in source or fin not in source:
        raise RuntimeError("Structure inattendue : " + debut)

    a = source.index(debut)
    b = source.index(fin, a)

    return source[:a] + nouveau.strip() + "\n\n\n" + source[b:]

# Nouvelle recherche des souvenirs
souvenirs = '''
def rechercher_souvenirs(question, limite=10):
    """Recherche pondérée des souvenirs personnels et techniques."""

    mots = extraire_mots(question)
    if not mots:
        return []

    synonymes = {
        "projet": {"developpe", "assistant", "application"},
        "orion": {"assistant", "developpe", "intelligent"},
        "application": {"assistant", "android", "apk"},
        "intelligence": {"ia", "assistant", "intelligent"},
    }

    etendus = set(mots)
    for mot in mots:
        etendus.update(synonymes.get(mot, set()))

    resultats = []

    with connexion() as db:
        lignes = db.execute(
            "SELECT * FROM souvenirs WHERE actif=1"
        ).fetchall()

    for ligne in lignes:
        texte = " ".join(str(ligne[k] or "") for k in (
            "categorie", "domaine", "sujet", "contenu"
        ))

        contenu = extraire_mots(texte)
        communs = mots.intersection(contenu)
        communs_etendus = etendus.intersection(contenu)

        if not communs_etendus:
            continue

        score = 0.0
        score += len(communs) * 24
        score += len(communs_etendus - communs) * 9

        categorie = normaliser(ligne["categorie"] or "")
        sujet = normaliser(ligne["sujet"] or "")
        texte_normalise = normaliser(texte)
        question_normalisee = normaliser(question)

        if "personnel" in categorie:
            score += 12

        if "orion" in mots and "orion" in contenu:
            score += 35

        if "projet" in mots and (
            "developpe" in contenu or "assistant" in contenu
        ):
            score += 15

        if sujet and sujet in question_normalisee:
            score += 15

        if len(communs) >= 2:
            score += 10

        resultat = dict(ligne)
        resultat["score"] = round(score, 2)
        resultats.append(resultat)

    resultats.sort(
        key=lambda x: (
            x["score"],
            x.get("date_modification", "")
        ),
        reverse=True
    )

    return resultats[:max(1, min(int(limite), 30))]
'''

# Recherche conversationnelle : privilégie les questions,
# évite de traiter les anciennes réponses comme des faits.
conversations = '''
def rechercher_conversations(question, limite=10):
    """Retrouve les conversations pertinentes sans privilégier
    les réponses anciennes simplement parce qu'elles sont longues."""

    mots = extraire_mots(question)
    if not mots:
        return []

    question_normalisee = normaliser(question)
    resultats = []

    with connexion() as db:
        lignes = db.execute("""
            SELECT * FROM conversations
            ORDER BY id DESC LIMIT 500
        """).fetchall()

    expressions_erreur = (
        "moteur ia local est momentanement indisponible",
        "je n'ai pas trouve de resultat",
        "je n'ai pas de souvenirs personnels",
    )

    for ligne in lignes:
        ancienne_question = str(ligne["question"] or "")
        ancienne_reponse = str(ligne["reponse"] or "")

        if normaliser(ancienne_question) == question_normalisee:
            continue

        if any(e in normaliser(ancienne_reponse)
               for e in expressions_erreur):
            continue

        mots_question = extraire_mots(ancienne_question)
        mots_reponse = extraire_mots(ancienne_reponse[:1200])

        correspondances_question = mots.intersection(mots_question)
        correspondances_reponse = mots.intersection(mots_reponse)

        score = 0.0

        if mots:
            score += (
                len(correspondances_question) / len(mots)
            ) * 75

            score += (
                len(correspondances_reponse) / len(mots)
            ) * 15

        # Reconnaissance du thème ORION.
        if "orion" in mots and "orion" in mots_question:
            score += 25

        if score < 20:
            continue

        resultat = dict(ligne)
        resultat["score"] = round(score, 2)
        resultats.append(resultat)

    resultats.sort(
        key=lambda x: (
            x["score"],
            x.get("date_creation", "")
        ),
        reverse=True
    )

    return resultats[:max(1, min(int(limite), 20))]
'''

sauvegarde = FICHIER + ".backup_" + datetime.now().strftime("%Y%m%d_%H%M%S")
shutil.copy2(FICHIER, sauvegarde)

try:
    source = remplacer(
        source,
        "def rechercher_souvenirs(question, limite=10):",
        "def ajouter_conversation(question, reponse):",
        souvenirs
    )

    source = remplacer(
        source,
        "def rechercher_conversations(question, limite=10):",
        "def creer_association(id_a, id_b, relation=",
        conversations
    )

    with open(FICHIER, "w", encoding="utf-8") as f:
        f.write(source)

    py_compile.compile(FICHIER, doraise=True)

except Exception as erreur:
    shutil.copy2(sauvegarde, FICHIER)
    print("ECHEC : restauration effectuée.")
    raise

print("CORRECTIF DE MEMOIRE INSTALLE")
print("Sauvegarde :", sauvegarde)
print("Recherche pondérée : OK")
print("Recherche conversationnelle : OK")
print("Syntaxe Python : OK")
