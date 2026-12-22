import os
import re
import shutil
from datetime import datetime

BASE = os.path.dirname(os.path.abspath(__file__))
brain = os.path.join(BASE, "brain.py")
server = os.path.join(BASE, "server.py")

# Sauvegardes
suffixe = datetime.now().strftime("%Y%m%d_%H%M%S")
shutil.copy2(brain, brain + ".backup_" + suffixe)
shutil.copy2(server, server + ".backup_" + suffixe)

with open(brain, "r", encoding="utf-8") as f:
    code = f.read()

if "def generer_reponse_ia(message):" in code:
    raise SystemExit("Qwen semble déjà intégré dans brain.py. Arrêt.")

# Import réseau local
code = code.replace(
    "import os\n",
    "import os\nimport urllib.request\nimport urllib.error\n",
    1
)

# Fonction de génération Qwen
fonction = '''

def generer_reponse_ia(message):
    """Interroge le moteur Qwen local."""

    donnees = {
        "messages": [
            {
                "role": "system",
                "content": (
                    "Tu es ORION, un assistant numérique intelligent. "
                    "Tu réponds en français, clairement et précisément. "
                    "Tu distingues les faits des hypothèses. "
                    "Tu n'inventes pas de souvenirs ni d'informations. "
                    "Tu reconnais tes limites lorsque tu ne sais pas."
                )
            },
            {
                "role": "user",
                "content": message
            }
        ],
        "temperature": 0.7,
        "max_tokens": 256
    }

    requete = urllib.request.Request(
        "http://127.0.0.1:8080/v1/chat/completions",
        data=json.dumps(donnees).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST"
    )

    try:
        with urllib.request.urlopen(requete, timeout=90) as resultat:
            reponse = json.loads(resultat.read().decode("utf-8"))

        contenu = reponse["choices"][0]["message"]["content"].strip()

        if contenu:
            return contenu

        return "Je n'ai pas réussi à formuler une réponse."

    except Exception as erreur:
        return (
            "Mon moteur IA local est momentanément indisponible. "
            "Vérifie que le serveur Qwen fonctionne. "
            f"Détail : {erreur}"
        )

'''

marqueur = "def repondre(message):"

if marqueur not in code:
    raise SystemExit("Fonction repondre introuvable. Aucun changement effectué.")

code = code.replace(marqueur, fonction + "\n" + marqueur, 1)

# Remplacement de la réponse par défaut
debut = code.find("    # Réponse par défaut")

if debut == -1:
    raise SystemExit("Réponse par défaut introuvable.")

fin = code.find("\ndef main():", debut)

if fin == -1:
    raise SystemExit("Fin de brain.py introuvable.")

nouveau = '''    # Réponse générative : moteur IA Qwen local.
    reponse_ia = generer_reponse_ia(message)
    return terminer(message, reponse_ia)

'''

code = code[:debut] + nouveau + code[fin:]

with open(brain, "w", encoding="utf-8") as f:
    f.write(code)

# Connexion de la mémoire conversationnelle au serveur HTTP
with open(server, "r", encoding="utf-8") as f:
    serveur_code = f.read()

ancienne_importation = "from brain import repondre"

if ancienne_importation not in serveur_code:
    raise SystemExit("Importation de brain.py introuvable.")

serveur_code = serveur_code.replace(
    ancienne_importation,
    ancienne_importation +
    "\nfrom modules.memory_core.integration import memoriser_conversation",
    1
)

ancienne_ligne = "            resultat = repondre(message)"

if ancienne_ligne not in serveur_code:
    raise SystemExit("Appel de repondre introuvable.")

serveur_code = serveur_code.replace(
    ancienne_ligne,
    ancienne_ligne +
    '''
            try:
                memoriser_conversation(message, str(resultat))
            except Exception:
                logging.exception("Erreur de mémorisation")
''',
    1
)

with open(server, "w", encoding="utf-8") as f:
    f.write(serveur_code)

print("INTEGRATION QWEN TERMINEE")
print("Sauvegardes créées :", suffixe)
