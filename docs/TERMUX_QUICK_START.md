
## 0. Vérifier ou installer les dépendances Termux

Depuis `termux-runtime`, le contrôle simple ne modifie rien :

```sh
bash install_orion_termux.sh
```

Pour installer les paquets de base et les dépendances Python :

```sh
bash install_orion_termux.sh --install
```

Options facultatives : `--install --pdf` pour `pypdf`, `--install --ocr` pour Poppler/Tesseract et au moins une langue OCR (`fra` ou `eng`), ou `--install --voice` pour les commandes Termux:API. La cryptographie est installée via le paquet natif Termux `python-cryptography` (la contrainte Python accepte la version 50.x). L'application Android Termux:API doit toujours être installée séparément et ses permissions accordées. Cet installateur ne télécharge jamais `llama-server` ni de modèle GGUF, ne remplace aucune donnée utilisateur et ne migre rien automatiquement.

# Configuration du lancement Termux ORION

Le raccourci final refuse volontairement de démarrer si les chemins du moteur
et du modèle ne sont pas configurés. Il ne télécharge pas de binaire ni de GGUF
et ne devine jamais leur emplacement.

## 1. Repérer les fichiers déjà installés

Dans Termux, identifiez le véritable exécutable `llama-server` et le fichier
GGUF présent sur l'appareil. Ne remplacez pas un modèle existant et ne copiez
pas de nouveau modèle avant d'avoir vérifié l'espace libre.

## 2. Configurer les chemins

Créez un fichier dédié `~/.orion-env` (plutôt que de charger tout le profil
interactif `~/.bashrc`) avec les variables suivantes, en remplaçant les
exemples par les chemins réels :

```sh
export ORION_LLAMA_SERVER="$HOME/chemin/reel/llama-server"
export ORION_GGUF_MODEL="$HOME/chemin/reel/modele.gguf"
# Calculer l'empreinte réelle avant de la renseigner :
sha256sum "$ORION_GGUF_MODEL"
export ORION_GGUF_SHA256="COLLER_ICI_LES_64_CARACTERES_HEXADECIMAUX"
export ORION_QWEN_CONTEXT=2048
export ORION_QWEN_THREADS=3
export ORION_DATA_ROOT="$HOME/ORION_DATA"
# Facultatif : active la mémoire personnelle, qui reste soumise aux demandes explicites.
# export ORION_ENABLE_PERSONAL_MEMORY=1
# Répertoire conteneur : ORION y crée le sous-dossier data/ partagé.
```

Protégez ce fichier et chargez-le dans la session courante :

```sh
chmod 600 ~/.orion-env
source ~/.orion-env
test -x "$ORION_LLAMA_SERVER"
test -f "$ORION_GGUF_MODEL"
printf '%s  %s\n' "$ORION_GGUF_SHA256" "$ORION_GGUF_MODEL" | sha256sum -c -
```

Le raccourci ne source que ce fichier dédié. Il ne lance pas les commandes
interactives éventuellement présentes dans `~/.bashrc`.

`ORION_DATA_ROOT` désigne le répertoire conteneur (par défaut `$HOME/ORION_DATA`), pas le sous-dossier `data/`. ORION range les données persistantes sous `$HOME/ORION_DATA/data/` : memory/, knowledge/, conversations/, documents/, tasks/, skills/, automation/, sync/ et security/. Cette convention évite un `data/data/` accidentel et correspond au chemin portable Kotlin `<root>/data/`.


Le superviseur refuse également de réutiliser un service inconnu qui répondrait déjà sur le port 8080 : arrêtez tout serveur llama.cpp/Qwen lancé séparément avant de démarrer le raccourci ORION. Cela évite d'envoyer les conversations à un service local non vérifié.

Avant tout chargement, le superviseur recalcule le SHA-256 du GGUF par blocs de 1 Mio et refuse le démarrage si l'empreinte ne correspond pas. Une empreinte manquante ou mal formée bloque également le lancement.

Le raccourci active aussi la persistance locale des conversations dans `data/`
via `--save-conversations`. Le serveur Qwen écoute exclusivement sur `127.0.0.1:8080`; l'API ORION et l'interface JARVIS écoutent sur `127.0.0.1:8002`. Le contexte et le nombre de threads sont bornés par le
superviseur. Le démarrage attend le endpoint `/health`; en cas d'échec, le
processus géré est arrêté.

## 3. Préserver les anciennes données Termux

L'ancienne configuration pouvait créer les fichiers mémoire dans `data/data/`. Avant le premier lancement avec la nouvelle racine (`$HOME/ORION_DATA`), vérifiez si ce dossier existe. La migration est explicite, prévisualisée et non destructive :

```sh
cd "$HOME/chemin/vers/ORION-ULTIMATE/termux-runtime"
python start_orion_termux.py --data "$HOME/ORION_DATA" --migrate-legacy-data
```

ORION affiche le nombre de fichiers et leur taille, puis attend que vous tapiez exactement `OUI`. Seules les catégories portables memory/, knowledge/, conversations/, documents/, tasks/ et security/ sont copiées. Les collisions différentes bloquent toute la migration avant la première copie; les fichiers déjà identiques sont ignorés. La source `data/data/` n'est jamais supprimée. Relancer la migration est sans danger.

## 4. Installer le raccourci

Depuis le répertoire `termux-runtime`, exécutez :
`bash install_orion_shortcut.sh`.

Installez Termux:Widget depuis une source compatible avec votre installation
Termux, ajoutez le widget ORION à l'écran d'accueil et sélectionnez le script
ORION. Le script démarre Qwen, puis l'interface JARVIS locale.

## Limites actuelles

- Le raccourci démarre le moteur Qwen géré par ce processus et la console Web.
- Le port 8002 est désormais l'API ORION unifiée et l'interface JARVIS : santé, conversation, mémoire, documents, compétences, voix et traduction partagent le même runtime. L'ancien serveur API de référence n'est pas lancé, afin d'éviter un second CORE et une mémoire parallèle.
- La fermeture de la session/lanceur arrête le moteur Qwen démarré par celui-ci.
- La mémoire, les conversations, les compétences et les documents restent
  soumis à leurs options de configuration existantes.
- Aucun microphone n'est activé automatiquement.
- Vérifier sur le téléphone le comportement Android de Termux:Widget, l'ouverture
  du navigateur, les chemins, la mémoire disponible et la température.


## 5. Extraction PDF et OCR facultatif

L'extraction PDF textuelle utilise `pypdf` lorsqu'il est installé. Dans Termux,
installez-le dans l'environnement Python utilisé par ORION :

```sh
python -m pip install pypdf
```

L'OCR des PDF scannés est optionnel et reste désactivé par défaut. Il requiert
les exécutables `pdftoppm` (Poppler) et `tesseract`. Installez les paquets
Termux correspondants si disponibles dans votre dépôt, puis vérifiez :

```sh
command -v pdftoppm
command -v tesseract
tesseract --list-langs
```

Pour demander explicitement l'OCR dans le mode terminal :

```text
/document --ocr /chemin/vers/scan.pdf
```

Sans `--ocr`, aucun OCR n'est lancé. Le rendu est limité à 8 pages, à une
dimension maximale de 1600 pixels et à une durée bornée par commande. Les
fichiers temporaires sont supprimés à la fin. Le texte PDF classique reste
limité aux premières pages configurées et à la limite de caractères du moteur.

## Documents PDF et OCR (facultatif)

- L'extraction de texte PDF utilise `pypdf` si ce module Python est installé. Sans lui, ORION indique que le format PDF n'est pas disponible; il ne prétend pas avoir lu le document.
- L'OCR des PDF numérisés nécessite `pdftoppm` (Poppler) et `tesseract` accessibles dans `PATH`, avec au moins une donnée linguistique installée (`fra` ou `eng`); ORION utilise les deux si elles sont disponibles. Il n'est lancé que lorsque l'utilisateur demande explicitement l'OCR.
- Le pipeline limite les fichiers à 12 Mio, les pages rendues à 8 par opération, les images de page à 8 Mio et le texte extrait à 500 000 caractères. Les fichiers temporaires sont supprimés à la fin de l'opération.
- L'extraction PDF actuelle ne traite que les premières pages dans la limite configurée. Pour un long document, ORION doit signaler ce caractère partiel avant qu'on considère le contenu comme complet.

## Dépendances Python

Depuis le dossier `termux-runtime`, installez les dépendances listées pour les tests et la synchronisation :

```sh
python -m pip install -r requirements-sync.txt
```

Pour activer l'extraction PDF textuelle, installez également `pypdf` :

```sh
python -m pip install pypdf
```

Ces dépendances sont optionnelles pour les fonctions qui ne les utilisent pas. Le runner de validation indiquera explicitement les modules manquants au lieu de les masquer.


## Compétences et permissions

ORION fournit des handlers concrets pour la recherche mémoire, la recherche Web, la lecture du document explicitement sélectionné, l'état du moteur, l'état de l'appareil, la lecture vocale et l'ouverture d'une application Android. Chaque compétence doit d'abord être accordée explicitement depuis le panneau COMPÉTENCES de l'interface JARVIS ou via `/skill grant ID` dans le mode terminal; les actions locales exigent ensuite une confirmation. La recherche mémoire exclut les données personnelles par défaut. La mémoire personnelle reste désactivée sauf si `ORION_ENABLE_PERSONAL_MEMORY=1` est ajouté volontairement à `~/.orion-env`; même activée, une information n'est enregistrée que sur demande explicite et après confirmation de la compétence.

## Traduction français ↔ anglais

Le traducteur utilise d'abord le modèle Qwen local, sans envoyer le texte à un fournisseur externe. Les longs textes sont découpés en blocs bornés. ORION indique que la traduction est générée par le modèle et recommande de vérifier les noms propres et termes techniques. Si le modèle local est indisponible, le dictionnaire embarqué ne fournit qu'une traduction lexicale partielle, clairement étiquetée comme telle.


### Rappels locaux

Les compétences `reminder.create`, `reminder.cancel` et `reminder.list` gèrent les rappels dans `data/reminders/`. La création et l'annulation demandent un accord de compétence et une confirmation par conversation; la consultation liste les rappels actifs. Si Termux:API (`termux-notification`) est disponible, ORION tente d'afficher une notification à l'échéance. **Limite importante :** cette version ne fonctionne pas comme alarme Android indépendante; la livraison automatique n'est garantie que lorsque le processus ORION est actif. Au redémarrage, ORION vérifie et signale les rappels arrivés à échéance.

Le serveur est configuré en CPU uniquement, avec un seul slot d'inférence, un batch de 128 et un micro-batch de 64 pour limiter les pics de mémoire sur le téléphone.


Si le port `8002` est déjà occupé par l'ancien serveur Termux, le nouveau lanceur refuse de basculer silencieusement vers un autre port. Arrêtez proprement l'ancien service avant le premier démarrage. Le même principe s'applique au port Qwen `8080` : aucun service local non géré n'est réutilisé.
