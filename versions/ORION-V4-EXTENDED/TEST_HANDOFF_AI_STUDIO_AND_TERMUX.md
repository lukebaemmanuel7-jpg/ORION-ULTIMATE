# ORION V4 Extended — dossier de validation croisée

## But
Valider exactement cette copie `versions/ORION-V4-EXTENDED/` dans deux environnements avant toute fusion ou installation durable :
1. Google AI Studio (analyse du projet Web/TypeScript et tests de son environnement).
2. Termux F-Droid sur Infinix X6725 / Android 15 (scripts, passerelle locale, widgets et intégrations Android réelles).

La branche source est `integration/orion-v4-extended`. La V4 originale et `main` ne doivent pas être modifiées par ces essais.

## Import dans Google AI Studio
- Source exacte : branche `integration/orion-v4-extended` du dépôt `lukebaemmanuel7-jpg/ORION-ULTIMATE`, dossier `versions/ORION-V4-EXTENDED/`. Importer cette copie dans AI Studio et travailler sur une copie de test.
- Ne pas importer seulement le sous-dossier `termux-widget/` : l'application Web, les modules CORE, les tests et les manifestes font partie du périmètre.
- Vérifier que le dossier contient `package.json`, `src/`, `termux-widget/`, `src/test/`, `termux-widget/tests/` et `docs/`.
- Installer les dépendances, puis exécuter dans ce dossier :
  ```bash
  npm install
  npm run lint
  npm test
  npm run build
  python -m unittest discover -s termux-widget/tests -v
  ```
- Fournir les sorties complètes, le code de retour et les erreurs, sans modifier les tests pour faire disparaître un échec.
- Effectuer une revue des imports, des routes CORE, de l'adaptateur embeddings, du panneau Kiwix, des dépendances et de la cohérence des contrats API.
- Toute correction proposée par AI Studio doit être renvoyée sous forme de diff ciblé. Ne pas écraser la branche complète et ne pas supprimer les contrôles de sécurité pour faire passer les tests.

## Essais Termux — phase sans modèle
Effectuer d'abord les essais sans Qwen adaptatif et sans toucher aux modèles ou données existants :
- Vérifier les versions Android, Termux, Python et Bash.
- Exécuter les diagnostics hors ligne.
- Contrôler les permissions et les raccourcis Termux:Widget.
- Démarrer, vérifier l'état, arrêter, puis redémarrer la passerelle V4.
- Vérifier l'authentification, le refus d'un jeton incorrect, les réponses d'état, l'absence de port public et l'absence de processus résiduel après arrêt.
- Vérifier que le mode par défaut reste le démarrage V4 classique (`ORION_QWEN_ADAPTIVE=0`).

Commandes de contrôle (depuis la racine de la copie de test) :
```bash
bash -n termux-widget/bin/orion-start
bash -n termux-widget/bin/orion-stop
bash -n termux-widget/bin/orion-status
bash -n termux-widget/lib/orion_common.sh
python -m compileall -q termux-widget/server
python -m unittest discover -s termux-widget/tests -v
```

Ne lancer l'installation que dans une copie de test et après sauvegarde. Ne pas exécuter `orion-uninstall --purge-all`.

## Essais Qwen adaptatif — phase conditionnelle
Ne commencer cette phase que lorsque les ressources réelles sont disponibles :
- binaire `llama-server` compatible et exécutable ;
- deux GGUF distincts correspondant aux modèles primaire et fallback ;
- SHA-256 calculés localement sur les fichiers exacts ;
- fichier `~/.orion/qwen-models.json` privé (0600), complété avec les chemins et empreintes réels ;
- jeton `~/.orion/state/qwen-gateway.token` privé (0600), 43 caractères base64url.

Le manifeste `qwen-models.example.json` est un exemple non opérationnel. Ne pas y inventer d'empreintes. Le mode adaptatif est opt-in via `ORION_QWEN_ADAPTIVE=1`; il ne doit pas être activé par défaut pendant cette campagne.

Scénarios : configuration absente/invalide, mauvais jeton, empreinte erronée, port occupé, RAM sous le seuil, sélection du modèle principal, bascule vers fallback, échec d'inférence, arrêt propre et absence de processus enfant orphelin. Relever RAM, stockage, PID, ports et journaux sans publier les jetons.

## Limites connues à ne pas confondre avec des tests échoués
- Les 32 domaines principaux relèvent du brouillon maître récupéré ; ne pas créer de fichiers ou d'identités fictifs pour les représenter.
- Les routes Kiwix et recherche Web sont maintenant raccordées au pont V4 actif ; elles doivent être validées de bout en bout. Le lecteur ZIM nécessite python-libzim en option.
- OCR et télémétrie sont raccordés au pont actif ; la disponibilité réelle de Termux:API, des zones thermiques et de Tesseract reste dépendante de l'appareil et doit être testée.
- Aucun service embeddings ni modèle embeddings n'est fourni sur le port 8083 ; le RAG doit conserver son repli lexical.
- Aucun modèle GGUF, binaire llama-server, archive ZIM ou configuration active n'est inclus.
- L'application Android native reste en attente.
- Les tests de cette branche, la compilation TypeScript et le build Web doivent être exécutés dans AI Studio ; les essais physiques doivent être exécutés dans Termux.

## Rapport à retourner
Pour chaque environnement, transmettre :
- version/commit exact testé ;
- commandes exécutées et codes de sortie ;
- nombre de tests passés/échoués/ignorés ;
- erreurs et journaux pertinents expurgés de tout jeton ;
- modèle, binaire et empreintes réellement utilisés, si la phase Qwen est autorisée ;
- confirmation explicite que la V4 d'origine et les données utilisateur n'ont pas été modifiées.

## Règle de sortie
Aucune fusion dans `main`, aucune installation sur le runtime principal et aucune déclaration « prêt pour production » avant revue des résultats des deux environnements et correction des régressions constatées.


## Routes d'extension à valider après appairage
- `GET /v1/kiwix/status` : statut catalogue, espace consommé et disponibilité réelle du lecteur libzim.
- `POST /v1/kiwix/catalogue` : recherche OPDS en lecture seule.
- `POST /v1/kiwix/download` : téléchargement uniquement après action utilisateur ; vérifier le cas 409 de confirmation de taille, l'absence de SHA-256 et le plafond 2 Gio.
- `POST /v1/kiwix/search` et `POST /v1/kiwix/article` : doivent retourner 503 proprement si python-libzim est absent.
- `POST /v1/research` : vérifier les délais, l'indisponibilité d'un fournisseur, le filtrage des URL et le caractère transitoire des résultats.
- Vérifier chaque route sans jeton, avec jeton invalide, avec origine non autorisée, avec corps trop volumineux et avec champs malformés.
- Dans l'interface Web, ouvrir le panneau « bibliothèque Termux connectée » et confirmer que les fonctions locales historiques de catalogue ZIM restent accessibles séparément.
- Vérifier que la recherche externe reste désactivée quand le paramètre de confidentialité est désactivé et que la recherche Termux n'enregistre aucune connaissance sans approbation.

- `GET /v1/device` : vérifier que les champs non accessibles sont explicitement indisponibles, sans valeurs simulées.
- `POST /v1/ocr` : tester refus sans `user_approved=true`, formats autres que PNG/JPEG, signatures invalides, image trop grande, Tesseract absent, délais dépassés et suppression du fichier temporaire après succès/échec.


## Vérification complémentaire du serveur embeddings
- Ne pas activer le manifeste tant que le GGUF exact n'est pas présent.
- Copier embeddings-model.example.json vers ~/.orion/embeddings-model.json, conserver enabled=false jusqu'à validation locale du modèle et de la configuration.
- Après activation explicite, exécuter bin/orion-embeddings start, vérifier le PID, le journal et l'écoute loopback 127.0.0.1:8083, puis tester /v1/embeddings via la passerelle ORION.
- Tester SHA-256 incorrect, taille incorrecte, fichier absent, binaire absent, port occupé et arrêt propre.

## Vérification du module Android natif preview
- Ouvrir android-native/ comme projet Gradle isolé avec Android SDK 35 et JDK 17.
- Compiler et installer uniquement sur un appareil ou émulateur de test.
- Vérifier que l'app ne demande ni caméra ni microphone, que l'accès WebView reste limité à loopback HTTP et HTTPS, que l'UI locale est accessible uniquement quand le serveur Web local tourne, et que les balayements tactiles naviguent correctement.
- Ce preview ne valide pas la reconnaissance gestuelle par caméra, l'intégration native Termux, ni une livraison APK de production.
