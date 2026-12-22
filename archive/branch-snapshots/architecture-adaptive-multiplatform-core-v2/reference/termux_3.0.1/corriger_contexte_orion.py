import re
import shutil
import py_compile
from pathlib import Path
from datetime import datetime

fichier = Path("brain.py")
source = fichier.read_text(encoding="utf-8")

debut = source.find("def construire_contexte_ia(message):")
fin = source.find("def generer_reponse_ia(message):")

if debut < 0 or fin < 0 or fin <= debut:
    raise SystemExit("ERREUR : fonctions introuvables. Aucun changement effectué.")

sauvegarde = Path(
    "brain.py.backup_contexte_" + datetime.now().strftime("%Y%m%d_%H%M%S")
)
shutil.copy2(fichier, sauvegarde)

nouvelle_fonction = r'''
def construire_contexte_ia(message):
    """Construit un contexte fiable, pertinent et compact pour Qwen."""

    sections = []
    texte = str(message).lower().strip()

    erreurs_connexion = (
        "moteur ia local est momentanément indisponible",
        "http error 400",
        "http error 500",
        "serveur qwen fonctionne",
        "connection refused",
        "timed out",
    )

    # Les tests et souvenirs techniques non personnels sont exclus.
    try:
        souvenirs = rechercher_memoire(message, limite=10)

        if souvenirs and "aucun souvenir correspondant" not in souvenirs.lower():
            blocs = re.split(r"\n\s*\n", souvenirs)
            retenus = []

            for bloc in blocs:
                bas = bloc.lower()

                if "catégorie : test" in bas or "categorie : test" in bas:
                    continue

                if "pertinence :" in bas:
                    retenus.append(bloc.strip())

            if retenus:
                sections.append(
                    "SOUVENIRS PERTINENTS ET CONSERVÉS :\n"
                    + "\n\n".join(retenus[:3])[:850]
                )
    except Exception as erreur:
        print("[MEMOIRE] Recherche indisponible :", erreur)

    # Les anciennes conversations ne sont retenues que si elles
    # ne contiennent pas de réponses techniques erronées.
    try:
        from modules.memory_core.integration import rechercher_conversation

        conversations = rechercher_conversation(message, limite=8)

        if conversations and "aucune conversation correspondante" not in conversations.lower():
            blocs = re.split(
                r"(?=\n?ID\s*:\s*\d+\s*\n)",
                conversations,
                flags=re.IGNORECASE
            )

            retenus = []

            for bloc in blocs:
                bas = bloc.lower()

                if any(erreur in bas for erreur in erreurs_connexion):
                    continue

                if "réponse :" in bas or "reponse :" in bas:
                    retenus.append(bloc.strip())

            if retenus:
                sections.append(
                    "ANCIENNES CONVERSATIONS UTILES :\n"
                    + "\n\n".join(retenus[:2])[:550]
                )
    except Exception as erreur:
        print("[MEMOIRE] Recherche conversationnelle indisponible :", erreur)

    # Seules les formulations explicites de suivi déclenchent
    # l'ajout de l'historique immédiat.
    mots_suivi = (
        "continue", "continuer", "développe", "developpe",
        "approfondis", "davantage", "pourquoi", "comment cela",
        "et aussi", "ajoute", "précise", "precise",
        "explique davantage", "ce dernier", "cette réponse",
        "cette reponse", "ce sujet", "la suite"
    )

    est_suivi = any(mot in texte for mot in mots_suivi)

    if est_suivi:
        try:
            contexte = charger_contexte()
            historique = contexte.get("historique", [])
            lignes = []

            for echange in reversed(historique):
                question = str(echange.get("question", "")).strip()
                reponse = str(echange.get("reponse", "")).strip()

                if not question or not reponse:
                    continue

                if any(erreur in reponse.lower() for erreur in erreurs_connexion):
                    continue

                lignes.append(
                    "Question précédente : " + question[:160]
                    + "\nRéponse précédente : " + reponse[:220]
                )

                if len(lignes) >= 2:
                    break

            if lignes:
                sections.append(
                    "CONTEXTE DE SUIVI :\n" + "\n".join(lignes)
                )

            sujet = str(contexte.get("sujet", "")).strip()

            mots_message = set(re.findall(r"[a-zA-ZÀ-ÿ0-9]+", texte))
            mots_sujet = set(re.findall(r"[a-zA-ZÀ-ÿ0-9]+", sujet.lower()))

            if sujet and mots_sujet and mots_sujet.intersection(mots_message):
                sections.append("SUJET EN COURS : " + sujet[:120])

        except Exception as erreur:
            print("[CONTEXTE] Historique indisponible :", erreur)

    if not sections:
        return "Aucun souvenir antérieur pertinent retrouvé."

    return "\n\n".join(sections)[:1500]


'''

source = source[:debut] + nouvelle_fonction + source[fin:]

# Réserve une marge de contexte suffisante pour Qwen.
source, nombre = re.subn(
    r'("max_tokens"\s*:\s*)384',
    r'\g<1>256',
    source,
    count=1
)

if nombre != 1:
    shutil.copy2(sauvegarde, fichier)
    raise SystemExit("ERREUR : paramètre max_tokens introuvable. Restauration effectuée.")

fichier.write_text(source, encoding="utf-8")

try:
    py_compile.compile(str(fichier), doraise=True)
except Exception:
    shutil.copy2(sauvegarde, fichier)
    raise SystemExit("ERREUR Python : ancienne version restaurée.")

print("CORRECTION APPLIQUÉE.")
print("Sauvegarde :", sauvegarde)
print("Syntaxe Python : OK")
print("Mémoire existante : conservée.")
print("Modèle Qwen : inchangé.")
