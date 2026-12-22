# ORION-ULTIMATE — dépôt unifié Web, Android et Termux

**ORION** (« Omniscient Responsive Information & Operations Network ») est l'assistant personnel francophone. Son identité et son autorité d'orchestration appartiennent au **CORE** ; Qwen est un moteur linguistique optionnel, jamais l'identité d'ORION.

Cette branche est le point de rassemblement du projet. Elle contient les trois surfaces logicielles et leur socle partagé : client Web React/TypeScript, application Android Kotlin, module Kotlin partagé `orion-core` et runtime Python Termux.

## Architecture unifiée

- **CORE central** : routage, autorisation, ordonnancement, audit et validation. Les moteurs linguistiques ne remplacent pas son autorité.
- **Client Web React/Vite** : interfaces, vues d'architecture et de supervision, domaines Web et adaptateurs de navigateur.
- **Application Android Kotlin** : interface Android, services locaux, intégrations système, passerelles de modèles et composants de sécurité.
- **Module partagé `orion-core`** : contrats et logique Kotlin réutilisables par l'application Android.
- **Runtime Termux Python** : exécution locale, Qwen/llama.cpp, mémoire, recherche, documents, synchronisation et bibliothèque Kiwix.
- **32 domaines principaux**, **10 domaines spécialisés**, **12 groupes transversaux**, six espaces mémoire et les contrats d'intégration sont décrits dans les documents d'architecture. Un gestionnaire enregistré ne signifie pas qu'un adaptateur externe ou matériel est opérationnel.
- Les domaines spécialisés doivent être activés à la demande puis revenir à leur état inactif. Le traitement des tâches reste sous l'autorité CORE et dans les limites de ressources configurées.

## Arborescence des projets

| Chemin | Rôle |
|---|---|
| `src/` | Client Web React/TypeScript, CORE Web, adaptateurs et interfaces |
| `android-app/` | Application Android Kotlin et composants natifs |
| `orion-core/` | Bibliothèque Kotlin partagée |
| `termux-runtime/` | Runtime Python, scripts Android/Termux et tests |
| `docs/` | Architecture, sécurité, installation et validation |
| `scripts/` | Préparation des ressources locales Web/vision |
| `web-client/` | Client React secondaire, isolé et non raccordé au CORE |
| `archive/branch-snapshots/` | Sources historiques distinctives conservées, non exécutables par défaut |

Le registre de consolidation est dans `docs/INTEGRATION_BRANCH_MANIFEST.md`. Le catalogue complet des branches est dans `docs/GITHUB_BRANCH_CATALOG.md`. Les intégrations complémentaires sont décrites dans `docs/integration/` ; les prototypes historiques non réconciliés restent isolés sous `archive/branch-snapshots/`.

## Capacités et limites connues

- **Documents (domaine 15)** : flux d'importation piloté par CORE ; PDF.js, Tesseract.js local, extraction Office et texte. Les ressources OCR doivent être installées et vérifiées.
- **Vision (domaine 07)** : analyse d'une image fournie avec MediaPipe et modèle local. Ce n'est pas une compréhension générale de scène ; modèle et ressources WASM requis.
- **Médias (domaine 22)** : génération locale synthétique WAV/WebM et fonctions de démonstration ; pas encore un studio audiovisuel complet.
- **Domotique (domaine 27)** : lecture seule des états Home Assistant après configuration d'une instance, d'une URL et d'un jeton à privilèges minimaux.
- **Mobilité (domaine 26)** : voiture, marche et vélo via les fournisseurs documentés. Les transports collectifs ne sont pas activés faute de données actuelles, de couverture et de licence vérifiées.
- **Statistiques Android** : moteur descriptif déterministe, écran local et capacité CORE.
- **Tâches Android** : écran natif, gestionnaire persistant dans les préférences chiffrées et mutations via capacités CORE avec confirmation ponctuelle ; échéances relatives et rappels Android associés, annulés lors de la clôture.
- **Coordination Android** : un coordinateur partagé dans le processus Android sérialise les générations, l'extraction documentaire, les sauvegardes/restaurations, les snapshots WorkManager et les opérations de synchronisation. Une seule opération active et une seule en attente ; la portée multi-processus n'est pas couverte.
- **Agents Termux** : extension séquentielle de 60 rôles avec admission locale limitée à une mission active et une en attente ; elle reste inactive, non raccordée au CORE et sans verrou inter-processus.
- **Connaissances hors ligne** : sept documents francophones sont fournis comme ressources statiques ; leur indexation automatique n'est pas encore garantie.
- **Kiwix** : catalogue et bibliothèque hors ligne sur le runtime qui possède les fichiers ; les téléchargements volumineux exigent le consentement prévu.
- **Android/Termux** : le code et les tests sont présents dans ce dépôt, mais leur présence ne prouve ni compilation, ni installation, ni fonctionnement sur le téléphone cible. Les tests/builds doivent être exécutés dans AI Studio, puis sur le téléphone.


## Client Web secondaire et archives

`web-client/` est un prototype de présentation React distinct du client principal `src/`. Il n'a pas de CORE ni d'API configurée et ne doit pas être présenté comme une interface opérationnelle. Les sources historiques non réconciliées sont conservées dans `archive/branch-snapshots/` ; elles ne font pas partie du build actif.

## Client Web secondaire (prototype isolé)

`web-client/` est distinct du client principal. Il n'a pas de CORE ni d'API configurée : il sert uniquement à examiner la présentation et la navigation.

```bash
cd web-client
npm install
npm run dev
```

Ne pas le considérer comme une interface ORION opérationnelle avant raccordement au CORE.

## Démarrage Web

Prérequis : Node.js et npm compatibles avec Vite 5.

```bash
npm install
npm run dev
```

Vérifications Web prévues :

```bash
npm run lint
npm test
npm run build
```

## Vérifications Kotlin / Android

Le dépôt contient `settings.gradle.kts`, `build.gradle.kts`, `orion-core/` et `android-app/`. Aucun Gradle Wrapper n'est fourni actuellement. Dans un environnement disposant de Gradle compatible, du JDK 17 et, pour Android, du SDK/NDK requis :

```bash
gradle :orion-core:test
gradle :android-app:app:testDebugUnitTest
gradle :android-app:app:assembleDebug
```

L'environnement Android doit notamment disposer du SDK 35, du NDK 27.2.12479018 et de CMake 3.22.1. Les tests instrumentés nécessitent un appareil ou émulateur Android et ne peuvent pas être remplacés par des tests JVM.

## Vérifications Termux

Depuis la racine du dépôt, avec Python et pytest disponibles :

```bash
python -m compileall -q termux-runtime
python -m pytest termux-runtime/tests
```

Les dépendances optionnelles sont séparées dans `termux-runtime/requirements-kiwix.txt` et `termux-runtime/requirements-sync.txt`. Ne pas déclarer Kiwix natif ou la synchronisation active si leurs dépendances et adaptateurs ne sont pas installés.

Le guide de démarrage Android–Termux est `docs/android/ANDROID_TERMUX_UNIFIED_STARTUP.md`.

## Sécurité et limites d'exécution

- Le microphone et la caméra ne doivent pas s'activer au démarrage ; leur utilisation exige une action explicite et un état visible.
- Les actions sensibles exigent l'autorisation adaptée. La reconnaissance ou la personnalisation ne remplace pas l'autorisation.
- Les données PRIVATE restent séparées des espaces de mémoire ordinaires.
- Aucun apprentissage durable ou enregistrement personnel implicite n'est autorisé.
- Les endpoints locaux, les modèles, les services externes et les permissions doivent être vérifiés sur leur environnement réel.
- Ne jamais inscrire de secrets, jetons, mots de passe ou clés privées dans les rapports AI Studio.

## Campagne de validation

Le point d'entrée est `docs/testing/AI_STUDIO_READINESS.md`, accompagné du prompt prêt à copier dans `docs/testing/AI_STUDIO_PROMPT.md`.

AI Studio doit d'abord vérifier qu'il dispose d'un environnement d'exécution avec terminal. S'il ne peut pas exécuter les commandes, il doit produire un audit statique et marquer les contrôles d'exécution comme **BLOQUÉS**, jamais comme réussis. Les essais réels Android, Termux, modèles locaux, caméra, microphone et services externes restent à effectuer sur les environnements correspondants.

Aucun test, lint, build, APK ou essai matériel n'est réputé réussi par la seule présence du code ou d'un bouton.
