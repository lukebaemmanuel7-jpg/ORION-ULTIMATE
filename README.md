# ORION ULTIMATE

Assistant personnel Android natif, conçu avec une priorité locale et une extension Termux facultative.

## Architecture Android

- Application Kotlin / Android SDK 35 / Java 17.
- Conversation locale avec moteur de base déterministe.
- Runtime GGUF via JNI et llama.cpp (version amont épinglée dans CMake).
- Import GGUF privé, vérification de signature/version et contrôle d'espace disque.
- Contrôle de la mémoire disponible avant de tenter de charger un modèle.
- Mémoire conversationnelle chiffrée AES-256-GCM avec clé Android Keystore.
- Mémoire personnelle activable explicitement ; elle est désactivée par défaut.
- Documents PDF, DOCX, TXT, MD, CSV et HTML : extraction locale, OCR des PDF scannés limité aux dix premières pages, stockage du texte extrait chiffré.
- Recherche locale dans les documents et connaissances, plus recherche Internet à la demande.\n- Repli web automatique facultatif, désactivé par défaut et activable dans les paramètres ; les questions envoyées au web quittent alors l’appareil.
- Enregistrement manuel d'un extrait web dans la base de connaissances.
- Traduction anglais/français sur l'appareil après téléchargement initial des modèles ML Kit.
- Reconnaissance vocale Vosk hors ligne en français et en anglais, avec synthèse vocale Android.
- Connexion Termux facultative par API authentifiée.

## Données locales

Les fichiers métier Android sont regroupés sous le répertoire privé de l'application :

`files/ORION_DATA/`

Sous-dossiers : `memory/`, `knowledge/`, `documents/`, `dictionaries/`, `models/`, `exports/`, `logs/`, `security/`.

Le répertoire est privé à l'application. Une exportation portable complète, incluant les données SQLite et les clés de chiffrement, doit encore être implémentée avant de considérer cette arborescence comme transférable telle quelle vers un autre téléphone. Les clés Android Keystore ne sont pas exportables.

## Termux:Widget

Les raccourcis d'installation, démarrage, état, chat et arrêt sont dans `termux/widget/`. Ils sont des scripts d'intégration : ils doivent être configurés et testés avec le véritable backend Termux installé sur l'appareil. Ils ne remplacent pas l'application Android autonome.

## Compilation

Depuis la racine du dépôt, avec Java 17, Android SDK 35, NDK `27.0.12077973`, CMake `3.22.1` et Gradle 8.9 :

```sh
gradle --no-daemon :android-app:app:assembleDebug
```

La préparation de l'APK télécharge les modèles Vosk FR/EN. La compilation native télécharge la version llama.cpp épinglée par CMake. Prévoir une connexion Internet, plusieurs Go d'espace temporaire et du temps de compilation.

## Tests et état de validation

Les tests unitaires du routeur de commandes sont dans `android-app/app/src/test/`.

**Important :** les modifications de cette branche sont des changements de code, pas une preuve de fonctionnement final. La compilation Gradle/CMake/NDK, les tests JNI, les essais sur Infinix X6725 / Android 15, la consommation RAM, l'import de modèles, l'OCR, les documents, la traduction et les scripts Termux doivent encore être exécutés avant fusion ou diffusion d'un APK.
