# ORION — intégration élargie des capacités manquantes

Date : 2026-12-02  
Branche de travail : `audit/foundation-0.5.0-integration-status-20261201`

## Travail effectivement réalisé dans cette étape

### 1. Adaptation matérielle Android — code raccordé
- Ajout de `AndroidOrionRuntimeProbe` : mesure best-effort de la RAM totale/disponible, stockage libre, nombre de cœurs CPU, ABI, batterie, état thermique et disponibilité réseau.
- Injection de ce profil dans le routeur de modèles.
- Déclaration des contraintes du candidat Termux/Qwen local : au moins 768 MiB de RAM disponible, quatre cœurs et ABI arm64-v8a ; priorité locale.
- Si la mesure ne peut pas être obtenue, le routeur conserve son ordre configuré et ne fabrique pas de valeurs.

Fichiers :
- `android-app/app/src/main/java/com/orion/assistant/AndroidOrionRuntimeProbe.kt`
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionRuntimeProfile.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionModelGatewayRouter.kt`

### 2. Recherche multi-fournisseurs — code raccordé
- Ajout de `DuckDuckGoInstantAnswerProvider`.
- Enregistrement avec Wikipédia FR dans `OrionUnifiedSearchEngine`.
- L'agrégateur déjà existant effectue les appels en parallèle, gère les échecs partiels, applique un délai global, déduplique, classe et met en cache les résultats.
- Le fournisseur DuckDuckGo utilisé est l'API Instant Answer : il fournit résumés et sujets associés, pas un index exhaustif du Web ni des résultats garantis pour toute requête.

Fichier :
- `android-app/app/src/main/java/com/orion/assistant/DuckDuckGoInstantAnswerProvider.kt`

### 3. Tests ajoutés
- Test de routage selon le profil réel injecté.
- Tests d'agrégation multi-fournisseurs, déduplication et tolérance à la panne d'un fournisseur.

Fichiers :
- `android-app/app/src/test/java/com/orion/assistant/core/OrionModelSelectionPolicyTest.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionUnifiedSearchEngineTest.kt`

## État des validations
- Modifications et fichiers relus via GitHub : **PASS**.
- Tests JUnit ajoutés : **PASS (présence dans le dépôt)**.
- Exécution JUnit/Gradle : **NOT RUN**, Gradle et Gradle Wrapper non disponibles.
- Compilation Android : **BLOCKED**, SDK Android/Gradle non disponibles dans cet environnement.
- Validation réseau des deux API : **NOT TESTED**.
- Validation sur Infinix X6725 : **NOT TESTED**.


## Complément réalisé après le rapport initial — sauvegarde DATA chiffrée

### Composant ajouté
- Nouveau `OrionDataBackupCipher` : chiffrement/déchiffrement AES-256-GCM authentifié.
- Dérivation de clé PBKDF2-HMAC-SHA256 avec 210 000 itérations, sel aléatoire de 16 octets et nonce aléatoire de 12 octets.
- En-tête versionné et authentifié comme données associées GCM ; rejet des versions inconnues, paramètres non pris en charge, enveloppes tronquées, tailles excessives et données altérées.
- Clé dérivée d'une phrase secrète fournie par l'utilisateur : elle n'est pas stockée dans l'APK ni liée à un appareil, ce qui rend le format transférable entre appareils. Le code appelant doit effacer le tableau de caractères de la phrase secrète après usage.
- Limite actuelle : 64 Mio par charge utile. Le composant chiffre un bloc déjà matérialisé en mémoire ; ce n'est pas encore un flux de sauvegarde complet.

Fichiers :
- `android-app/app/src/main/java/com/orion/assistant/core/OrionDataBackupCipher.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionDataBackupCipherTest.kt`

### Tests ajoutés
- Aller-retour de données binaires.
- Sel/nonce renouvelés à chaque chiffrement.
- Rejet d'une phrase secrète incorrecte.
- Rejet d'un en-tête modifié et d'une enveloppe tronquée.
- Rejet d'une phrase secrète trop courte.

Les tests sont présents mais leur exécution JUnit reste **NOT RUN** faute de Gradle/Wrapper dans l'environnement. Le chiffrement n'est pas encore raccordé à l'interface Android SAF ni au stockage DATA ; aucune sauvegarde/restauration utilisateur complète n'est donc déclarée disponible.


## Matrice honnête des 19 domaines demandés

| Domaine | État après cette étape |
|---|---|
| Intelligence et raisonnement | Fondations CORE et contexte existantes ; amélioration du modèle/raisonnement non achevée |
| Plusieurs modèles IA et sélection matérielle | Politique et routeur raccordés ; un seul fournisseur concret (Termux/Qwen), pas de sélection multi-modèles réelle |
| Mémoire avancée | Mémoire persistante et recherche lexicale existantes ; recherche sémantique, consolidation et contradictions à faire |
| Recherche Web multi-fournisseurs | Deux adaptateurs enregistrés (Wikipédia et DuckDuckGo Instant Answer) ; recherche Web exhaustive non fournie |
| Recherche approfondie | Non achevée : comparaison multi-sources et vérification factuelle structurée à développer |
| Documents PDF/DOCX/XLSX/PPTX/OCR | Import texte simple déjà raccordé ; formats avancés et OCR non intégrés |
| DATA export/import/sauvegarde | Chiffreur de sauvegarde portable ajouté et testé par tests unitaires présents ; orchestration export/import SAF, manifeste, restauration transactionnelle et connexion au DATA non raccordés |
| Synchronisation APK/Termux/PC | Non intégrée ; DATA reste privé à l'application Android |
| Voix | SpeechRecognizer/TTS déjà raccordés ; fiabilité micro et validation appareil non établies |
| Compréhension d'images | Non intégrée |
| Génération/modification d'images | Non intégrée |
| Analyse de données | Non intégrée comme module dédié |
| Programmation | Pas d'environnement d'exécution/analyse de code intégré |
| Outils/services externes | Ports CORE et adaptateurs existants ; registre d'outils et permissions unifiés à développer |
| Actions appareils | Non intégrées comme système d'actions autorisées complet |
| Automatisation | Audit des rappels existant ; moteur complet de tâches/déclencheurs non intégré |
| Personnalisation persistante | Préférences d'interface existantes ; profil comportemental unifié à développer |
| Sécurité | Chiffrement authentifié des sauvegardes par phrase secrète ajouté ; chiffrement au repos du DATA actif, Keystore et journal d'autorisations restent à faire |
| Multiplateforme | Architecture Android actuelle ; clients PC et protocole inter-appareils non intégrés |
| Adaptation matérielle | Sonde Android et politique de sélection raccordées ; seuils thermiques/batterie et profils PC restent à faire |

## Limites et précautions
- Le fournisseur DuckDuckGo Instant Answer ne doit pas être présenté comme une recherche générale exhaustive.
- Le modèle Qwen reste le seul moteur concret configuré dans l'application ; aucun second modèle n'a été inventé.
- Les capacités non raccordées ne sont pas déclarées opérationnelles.
- Aucun changement de `main` n'est effectué.
- Les intégrations sensibles (chiffrement/migration DATA, actions Android, synchronisation) nécessitent des transactions, tests et permissions dédiés ; elles ne doivent pas être simulées par des stubs.

## Suite du travail
Continuer l'intégration par des composants réellement exécutables et raccordés, en donnant la priorité au DATA portable sécurisé, à la mémoire structurée, aux formats documentaires avancés, puis aux outils/automatisations et capacités multimodales. Chaque étape doit être testée et rapportée sans revendiquer les validations indisponibles.
