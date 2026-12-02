# ORION — intégration élargie des capacités manquantes

Date : 2026-12-02  
Branche de travail : `integration/all-capabilities-core-bridge-20261202`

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



## Nouvelle intégration raccordée — sauvegarde et restauration DATA chiffrées

Date : 2026-12-02

### Réalisation
- Ajout de `OrionDataBackupManager`, qui relie le chiffreur AES-GCM au véritable dossier DATA de l'application.
- Export : collecte des fichiers DATA, archive ZIP bornée, chiffrement authentifié, écriture temporaire puis publication du fichier de sauvegarde.
- Import : déchiffrement/authentification avant extraction, validation stricte des chemins, limites de taille/nombre d'entrées, extraction dans un espace temporaire, puis publication avec sauvegarde temporaire des fichiers remplacés et rollback en cas d'erreur pendant l'opération.
- Ajout de `OrionFileDataStore.dataDirectory` pour exposer explicitement le dossier DATA utilisé par les dépôts mémoire/connaissances/historique.
- Raccordement dans `MainActivity` via les sélecteurs Android `ACTION_CREATE_DOCUMENT` et `ACTION_OPEN_DOCUMENT`, sans permission de stockage globale.
- Les paramètres proposent maintenant « Exporter une sauvegarde chiffrée » et « Restaurer une sauvegarde ».
- La phrase secrète est demandée à chaque opération, n'est pas sauvegardée par ORION et son tableau de caractères est effacé après l'opération.
- La restauration Android utilise volontairement la politique `REJECT_EXISTING` : si un fichier du DATA courant existe déjà, l'import est refusé plutôt que d'écraser silencieusement des données. Le moteur conserve aussi les modes KEEP/REPLACE pour des usages contrôlés.
- Après restauration, l'historique de conversation en mémoire est rechargé depuis DATA ; la vue de conversation est rafraîchie si elle est ouverte.

### Fichiers modifiés/ajoutés
- `android-app/app/src/main/java/com/orion/assistant/core/OrionDataBackupManager.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt`
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionDataBackupManagerTest.kt`

### Tests ajoutés
- Export chiffré et restauration dans un autre dossier DATA.
- Mauvaise phrase secrète : aucun fichier restauré.
- Conflit REJECT_EXISTING : données existantes préservées.
- KEEP_EXISTING : fichiers non conflictuels importés, fichiers existants préservés.

### Limites connues
- Les tests JUnit n'ont pas été exécutés dans cet environnement ; leur présence n'est pas une preuve de réussite.
- La compilation Android et la validation réelle sur Infinix restent à effectuer.
- Le gestionnaire matérialise l'archive en mémoire et limite la charge utile chiffrée à 64 Mio ; ce n'est pas encore un flux de sauvegarde de taille illimitée.
- La transaction de restauration protège contre les erreurs ordinaires pendant l'opération, mais ne possède pas encore le journal durable de reprise après coupure brutale déjà présent dans l'adaptateur JVM portable.
- La sauvegarde est chiffrée, mais le DATA actif reste en clair dans le stockage privé de l'application. Ce travail ne prétend pas activer le chiffrement au repos du DATA.
- La synchronisation automatique continue APK/Termux/PC n'est pas intégrée : ce composant fournit un transfert manuel chiffré par fichier de sauvegarde.


## Matrice honnête des 19 domaines demandés

| Domaine | État après cette étape |
|---|---|
| Intelligence et raisonnement | Fondations CORE et contexte existantes ; amélioration du modèle/raisonnement non achevée |
| Plusieurs modèles IA et sélection matérielle | Politique et routeur raccordés ; un seul fournisseur concret (Termux/Qwen), pas de sélection multi-modèles réelle |
| Mémoire avancée | Mémoire persistante et recherche lexicale existantes ; recherche sémantique, consolidation et contradictions à faire |
| Recherche Web multi-fournisseurs | Trois adaptateurs enregistrés (Wikipédia, DuckDuckGo Instant Answer et Bing RSS) ; recherche Web exhaustive non fournie |
| Recherche approfondie | Non achevée : comparaison multi-sources et vérification factuelle structurée à développer |
| Documents PDF/DOCX/XLSX/PPTX/OCR | Import texte simple déjà raccordé ; formats avancés et OCR non intégrés |
| DATA export/import/sauvegarde | Chiffreur + gestionnaire ZIP + sélecteurs Android SAF raccordés au DATA ; tests ajoutés mais non exécutés ; restauration transactionnelle sans journal de reprise après coupure |
| Synchronisation APK/Termux/PC | Transfert manuel chiffré par fichier de sauvegarde désormais raccordé ; synchronisation automatique/protocole commun toujours non intégré |
| Voix | SpeechRecognizer/TTS déjà raccordés ; fiabilité micro et validation appareil non établies |
| Compréhension d'images | Non intégrée |
| Génération/modification d'images | Non intégrée |
| Analyse de données | Non intégrée comme module dédié |
| Programmation | Pas d'environnement d'exécution/analyse de code intégré |
| Outils/services externes | Registre unifié raccordé au CORE, permissions OS vérifiées par adaptateur Android ; aucun catalogue complet de gestionnaires opérationnels encore enregistré |
| Actions appareils | Non intégrées comme système d'actions autorisées complet |
| Automatisation | Audit des rappels existant ; moteur complet de tâches/déclencheurs non intégré |
| Personnalisation persistante | Préférences d'interface existantes ; profil comportemental unifié à développer |
| Sécurité | Sauvegardes chiffrées/authentifiées par phrase secrète raccordées ; DATA actif en clair dans le stockage privé, Keystore et journal d'autorisations restent à faire |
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


## Mise à jour — 2026-12-02, branche integration/all-capabilities-core-bridge-20261202

- Le registre `OrionCapabilityRegistry` est ajouté et raccordé au constructeur du CORE.
- L'adaptateur Android `AndroidOrionCapabilityPermissionChecker` vérifie à l'exécution les permissions microphone/caméra et la disponibilité réseau. L'accès fichiers via SAF, les actions appareil et les comptes externes restent refusés par défaut en l'absence de consentement dédié.
- Le moteur unifié utilise désormais trois sources : Wikipédia FR, DuckDuckGo Instant Answer et Bing RSS. Bing RSS applique des délais réseau, une limite de réponse et des protections XML contre les entités externes.
- Tests unitaires ajoutés pour le registre de capacités et la validation des entrées Bing RSS.
- Compilation Kotlin/JVM isolée du registre et du fournisseur Bing RSS : PASS.
- Smoke test Kotlin exécuté pour capacité absente, permission refusée puis accordée, confirmation destructive et exception : PASS.
- Les tests JUnit/Gradle, la compilation Android complète, le fonctionnement réseau sur Android et le test sur Infinix restent NOT RUN / NOT TESTED.
- Les capacités non implémentées dans les autres domaines du tableau restent ouvertes. Ce complément ne constitue pas la fin des intégrations demandées.
