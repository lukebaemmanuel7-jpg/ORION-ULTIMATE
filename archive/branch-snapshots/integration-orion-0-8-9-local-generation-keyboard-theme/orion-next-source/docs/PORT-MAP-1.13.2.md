# Cartographie de portage — ORION 1.13.2 vers l'application Android historique

## Règle de sécurité

La source `app/` de la livraison 1.13.2 et l'application historique `android-app/` ne sont pas interchangeables. Le portage se fait par lots cohérents, avec compilation après chaque lot. Aucun fichier Kotlin isolé ne doit être copié dans `android-app/` si ses dépendances, ressources ou signatures d'API ne sont pas déjà présentes.

## Correspondance fonctionnelle

| Domaine | Source 1.13.2 | Destination historique | Dépendances / contrôle avant port |
|---|---|---|---|
| Activité et cycle de vie | `app/.../MainActivity.kt` | `android-app/app/.../MainActivity.kt` | Thème, WebView, permissions, Activity Result APIs, lifecycle |
| Pont JavaScript | `OrionBridge.kt` | classe bridge historique | Inventaire des méthodes JS, validation d'entrées, thread principal, fermeture des exécuteurs |
| Paramètres | `OrionSettings.kt` | préférences historiques | Clés SharedPreferences, migrations, Vault/AndroidKeyStore, valeurs par défaut |
| Orchestration | `Commander.kt` | routeur historique | Contrats de réponse, callbacks streaming, mémoire et commandes système |
| Réponse hors ligne | `OfflineAssistant.kt`, `ResponseProfile.kt` | service conversationnel historique | Kotlin/JDK, API settings, tests unitaires et appellations |
| IA distante | `LlmClient.kt` | client IA historique | Configuration, secrets, timeouts, réseau et consentement |
| IA locale | `LocalLlamaEngine.kt`, `LocalModelManager.kt`, JNI/CMake | moteur natif historique | Tag llama.cpp, JNI, NDK/CMake, ABI, mémoire disponible, licences |
| Mémoire | `MemoryDb.kt`, `MemoryEngine.kt` | stockage historique | Schéma SQLite, migration versionnée, suppression/export/consentement |
| Connaissances | `KnowledgeEngine.kt` | service de connaissances historique | parsing réseau/document, limites taille, provenance, stockage |
| Interface | `assets/www/index.html`, JS, CSS | assets historiques | API JS ↔ bridge, IDs DOM, navigation modale, accessibilité |
| Studio | `ui-customizer.js` et styles | interface historique | 13 composants, sauvegarde locale, reset, validation layouts |
| Automatisations | `ProactiveWorker.kt`, `ReminderWorker.kt` | workers historiques | WorkManager, fuseaux, notifications et opt-in |
| Sécurité | `SecurityGuard.kt`, `Vault.kt` | sécurité historique | Threat model, stockage secret, WebView, permissions ; audit heuristique ≠ antivirus |

## Ordre d'intégration obligatoire

1. **Socle Android** : Gradle, manifest, ressources, thème, wrapper, versions SDK/NDK et compilation vide.
2. **Paramètres et sécurité** : migrations de préférences, Vault, validation des entrées, tests de non-régression.
3. **Pont et interface** : contrat JS natif documenté, allowlist de méthodes, tests callbacks et navigation.
4. **Conversation** : ResponseProfile, OfflineAssistant, Commander, puis mémoire et connaissances.
5. **IA locale** : modèle de petite taille, JNI, gestion des erreurs et limites mémoire sur arm64.
6. **Système et automatisations** : rappels, notifications, actions Android et permissions explicites.
7. **Validation finale** : build release signé, installation/mise à jour, tests Android 15 et retour arrière.

## Conditions de clôture d'un lot

- Toutes les classes importées et ressources sont présentes ; aucune référence temporaire ou API fantôme.
- `assembleDebug` et les tests ciblés passent sur CI.
- Les erreurs sont corrigées, pas masquées par des blocs `runCatching` génériques.
- Le comportement est testé sur émulateur ou appareil lorsque le lot touche Android, WebView, JNI, permissions ou notifications.
- La documentation distingue tests statiques, compilation, test émulateur et test physique.

## Bloqueurs connus

- L'archive 1.13.2 ne contient pas `gradle-wrapper.jar` ; restaurer un wrapper Gradle officiel et vérifier son checksum.
- L'environnement local courant ne dispose ni de Gradle ni d'Android SDK ; aucun build APK local n'est donc possible ici.
- Le workflow historique compile le projet racine et ne doit pas être présenté comme compilant le sous-dossier de staging.
- La branche de staging n'est pas la branche principale et ne constitue pas encore une application intégrée.


## Correctif complémentaire du moteur JNI historique

Sur la branche GitHub de portage, `android-app/app/src/main/cpp/native-lib.cpp` a été corrigé pour protéger `last_error` avec le même mutex dans `nativeLoad` et `nativeLastError`. Cela supprime une lecture/écriture concurrente de l'état d'erreur pendant le chargement GGUF. Le correctif est statique et n'a pas encore été compilé avec le NDK ; il ne doit donc pas être présenté comme validé à l'exécution.


## Compatibilité Android 15 — correctif UI historique

`android-app/.../MainActivity.kt` applique désormais les insets système au conteneur racine. Le but est d'éviter que l'en-tête, les contrôles et le compositeur soient masqués par les barres système lorsque l'edge-to-edge est imposé avec targetSdk 35. Le code doit encore être compilé et vérifié sur un appareil Android 15, notamment en navigation gestuelle et à trois boutons.
