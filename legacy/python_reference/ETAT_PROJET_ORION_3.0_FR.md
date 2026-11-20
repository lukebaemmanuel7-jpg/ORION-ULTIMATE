# ORION 3.0 — état technique alpha03

## Objectif
Application Android autonome pour ses fonctions natives : aucun besoin de Python, Termux ou serveur local externe à l'exécution.

## Présent dans alpha03
- Application Android native Kotlin.
- Moteur local déterministe : salutations, heure, date, informations de base sur l'appareil et aide.
- Mémoire locale SQLite chiffrée AES-256-GCM avec clé Android Keystore ; migration depuis la base alpha02 en clair.
- Enregistrement, recherche, consultation, suppression ciblée et effacement confirmé des souvenirs.
- Interface de conversation locale et choix de thème.
- Service vocal au premier plan, commandes de réveil/veille/arrêt, notification persistante et synthèse vocale.
- Permissions limitées aux fonctions effectivement implémentées ; aucun accès réseau n'est demandé.

## Non terminé
- Le moteur n'est pas encore un LLM : il ne possède pas encore de raisonnement génératif avancé.
- Aucun modèle IA n'est inclus dans l'APK à ce stade.
- Vision par caméra, planificateur fiable, connectivité sécurisée aux appareils, synchronisation et fonctions avancées de studio restent à construire.
- La phrase de réveil dépend des capacités Android et peut être interrompue par le système ou le fabricant.

## État de livraison
- Sources alpha03 modifiées et contrôles statiques à effectuer.
- APK non fourni : l'environnement de construction ne contient ni Android SDK ni Gradle et ne permet donc pas de certifier une compilation.
- Le workflow GitHub Actions est conservé pour construire `app-debug.apk` dans un environnement Android configuré. L'artefact doit ensuite être installé et testé sur l'Infinix X6725.

## Sécurité
- La mémoire alpha03 est chiffrée au repos avec AES-GCM et une clé Android Keystore.
- La perte de la clé Keystore rend les souvenirs chiffrés illisibles ; ne pas désinstaller l'application avant d'avoir prévu une stratégie d'export/sauvegarde.
- Ne pas enregistrer de mots de passe, codes bancaires ou autres secrets dans la mémoire conversationnelle.
- Le service vocal affiche une notification et requiert une autorisation microphone explicite.
