# Point 13 — Expérience Termux complète

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
Statut : façade hôte et lanceur interactif ajoutés; intégration avec l'ancien moteur, les adaptateurs système et l'appareil réel à valider.

## Principe

Termux doit ouvrir une expérience ORION utilisable, pas seulement démarrer un serveur. Le lanceur est interactif et manuel. Aucun daemon, cron, démarrage microphone ou scan de stockage n'est ajouté.

## Intégrations de la façade

- **Conversation** : `OfflineConversationOrchestrator`, clarification, classification de risque et construction du prompt.
- **Modèle local** : client OpenAI-compatible limité à localhost, endpoint configurable, tailles et délais bornés; aucun hôte distant accepté.
- **Mémoire** : `OrionMemoryService` sur le dossier `data/`; mémoire personnelle et conservation de conversation désactivées par défaut.
- **Recherche Web** : `WebResearchOrchestrator`; les résultats ne sont pas mémorisés automatiquement. Enregistrement par sélection explicite.
- **Documents** : import d'un fichier explicitement fourni, plafond 12 Mio; sauvegarde uniquement des identifiants d'extraits sélectionnés. Les adaptateurs PDF/OCR sont injectables mais non configurés par défaut.
- **Traduction** : `TranslationService`; fournisseur externe désactivé sauf opt-in explicite.
- **Compétences** : façade unifiée, permissions et confirmations existantes. Sans adaptateur et permission explicite, les compétences ne s'exécutent pas.
- **Automatisations** : `run_due_automations()` est exposée mais appelée uniquement explicitement par le processus hôte; aucune tâche cachée.
- **Voix** : microphone explicitement activé, écoute à usage unique, TTS via Termux:API; aucune écoute permanente.
- **Diagnostic** : état modèle, microphone, mémoire et politique d'exécution en arrière-plan.

## Fichiers

- `termux-runtime/orion_termux_runtime.py`
- `termux-runtime/start_orion_termux.py`
- `termux-runtime/install_orion_shortcut.sh`
- `termux-runtime/tests/test_orion_termux_runtime.py`
- `docs/ORION_TERMUX_EXPERIENCE.md`

## Utilisation prévue

Depuis le dossier `termux-runtime` après installation des dépendances déjà requises :

```sh
python start_orion_termux.py
```

Options disponibles : `--data`, `--model-url`, `--no-web`. Le dossier de données par défaut est `~/ORION_DATA/data`, séparé du code. Pour préparer le raccourci, exécuter explicitement `bash install_orion_shortcut.sh` depuis ce dossier. Le lanceur, le raccourci et le pont `brain.py` honorent tous `ORION_DATA_ROOT` pour partager exactement le même dépôt portable sans déplacer les anciennes bases. L'utilisateur peut démarrer ORION via un raccourci Android pointant vers le script, mais la création et le test du raccourci sur l'appareil restent à faire.

## Commandes interactives

- Texte libre : conversation locale.
- `/status` : diagnostic.
- `/skills` et `/skill enable|disable|grant|revoke ID` : gestion persistante des compétences.
- `/skill history`, `/automation run`, `/automation history` : audit et lancement manuel des routines dues.
- `/voice on` puis `/listen` : consentement explicite et écoute ponctuelle.
- `/voice off` : désactivation du microphone.
- `/speak <texte>` : synthèse vocale.
- `/search <question>` : recherche Web avec demande de sélection explicite avant toute mémorisation.
- `/document <chemin>` : import d'un fichier explicitement choisi, aperçu textuel et sélection des extraits à mémoriser.
- `/translate <texte>` : traduction vers le français.
- `/quit` : fermeture propre.

## Points de raccordement non prétendus comme terminés

- Le fichier historique `reference/termux_3.0.1/brain.py` possède maintenant un pont opt-in via `ORION_RUNTIME_V2=1`. Par défaut, le chemin historique reste inchangé. En mode v2, une erreur renvoie un état d'indisponibilité et ne retombe pas silencieusement sur des écritures/actions de l'ancien moteur. Les anciennes bases restent intactes; leur migration nécessite le plan de migration explicite existant.
- Le serveur Qwen doit réellement exposer `/health` et `/v1/chat/completions`; ce contrat doit être vérifié sur la configuration Termux existante. L'URL est limitée à localhost; aucun fournisseur LLM distant n'est accepté par ce client.
- Le fournisseur Web utilise l'implémentation existante; validation réseau/SSRF sur Termux nécessaire.
- Les adaptateurs de compétences concrets (applications Android, état appareil, accès fichiers, etc.) doivent être fournis par le host et ne sont pas activés par défaut.
- Les automatisations périodiques ne se déclenchent pas automatiquement. Leur ordonnanceur Android/Termux et contraintes de batterie doivent être validés séparément.
- L'import de document est manuel; pas de surveillance automatique des fichiers.
- Le menu visuel de sélection des extraits et l'écran de configuration complet restent à réaliser; la CLI fournit une sélection textuelle explicite. Le script `install_orion_shortcut.sh` crée le lanceur `~/.shortcuts/ORION.sh` pour Termux:Widget; l'installation/activation du widget et le test sur téléphone restent à faire.
- La fédération Termux est couverte par `orion_federation.py` pour les primitives; aucun transport réseau ni synchronisation automatique n'est activé.
- Aucun script d'installation ne modifie le Termux déjà présent; les dépendances et permissions doivent être vérifiées avant toute installation. Le client de base n'a pas besoin de dépendance Python tierce; Termux:API et Termux:Widget sont des composants Android distincts à installer/autoriser par l'utilisateur.

## Validation

- Tests ajoutés : 6, **ADDED / NOT RUN**.
- Tests de fédération Termux : 11, **ADDED / NOT RUN**.
- Syntaxe Python, tests unitaires, exécution Termux réelle : **NOT RUN**.
- API Qwen réelle, Termux:API, accès fichiers Android et raccourci écran d'accueil : **NOT TESTED**.
- Infinix X6725 / Android 15 : **NOT TESTED**.
- Aucun APK généré et aucune modification de l'appareil effectuée.

Le point 13 est un socle d'intégration exécutable proposé, pas une installation Termux déjà validée.
