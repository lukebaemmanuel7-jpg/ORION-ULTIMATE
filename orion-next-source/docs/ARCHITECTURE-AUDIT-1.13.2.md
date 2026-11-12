# Audit d'architecture ORION — 1.13.2

## Périmètre
Audit statique de la source locale app/ : Kotlin, WebView/HTML/JS, pont JNI/C++, manifeste, Gradle et workflow GitHub Actions. Aucun appareil Android n'a été utilisé.

## Architecture observée
- Présentation : MainActivity charge les assets locaux via WebViewAssetLoader.
- Pont : OrionBridge expose des méthodes JavaScript vers Android ; la surface doit continuer à être réduite.
- Orchestration : Commander priorise mémoire, commandes locales et validations.
- IA : OfflineAssistant, LlmClient, LocalModelManager et LocalLlamaEngine couvrent les chemins hors ligne, réseau et GGUF.
- Données : MemoryDb, MemoryEngine, KnowledgeEngine et Vault.
- Système : actions téléphone, rappels, travailleurs proactifs, notifications et audit.
- Natif : native-lib.cpp appelle llama.cpp via JNI.

## Risques et écarts
1. Build non démontré : gradle-wrapper.properties existe mais gradle-wrapper.jar est absent de l'archive auditée ; ANDROID_HOME n'est pas configuré ici.
2. Version alignée : Gradle et panneau À propos portent 1.13.2, versionCode 40.
3. Voix : synthèse vocale et dictée à la demande existent ; réveil permanent non prouvé.
4. SecurityGuard est un audit heuristique indicatif, pas un antivirus ni une garantie anti-intrusion.
5. Mémoire : consentement, export et suppression complète doivent être couverts par des tests dédiés.
6. GGUF/JNI présent, mais compatibilité llama.cpp/NDK, mémoire et stabilité restent à compiler et tester sur appareil.
7. Studio de 13 composants présent ; validation statique ne prouve pas les parcours tactiles réels.
8. Le workflow racine ne déclenche pas explicitement la branche staging integration ; aucun build CI de cette source ne doit être présumé.

## Modifications locales 1.13.2
Détection de domaines par mots entiers ; préférences de profondeur et appellation par domaine via pont natif validé ; validation des valeurs avant écriture ; version cohérente ; tests Kotlin/JS/UI ; roadmap et audit.

## Non réalisé
Portage complet de la staging vers l'application historique, build APK/NDK, essai Infinix X6725/Android 15, mot de réveil permanent, audit de sécurité indépendant.


## Correctifs de fiabilité du profil conversationnel
Le motif de frontière de mot utilise désormais les classes Unicode regex correctement échappées dans la chaîne Kotlin. La décoration hors ligne insère de vrais sauts de ligne. Les tests ciblent explicitement les accents, apostrophes typographiques, faux positifs et formatage. La validation locale isolée passe avec 14 assertions ; cela ne remplace pas le build Android complet.
