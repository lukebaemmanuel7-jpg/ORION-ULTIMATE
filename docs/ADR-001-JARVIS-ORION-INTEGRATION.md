# ADR-001 — Intégration sélective de Jarvis Android dans ORION

- **Statut :** accepté pour prototypage, non fusionné dans la branche principale
- **Date :** 2026-11-10
- **Branche de chantier :** `integration/orion-jarvis-fusion`
- **Projet source étudié :** `alwin123098/jarvis-android`
- **Licence du projet source :** MIT (conserver LICENSE et les avis de copyright)

## Décision

ORION reste le produit, l'identité, l'application Android et l'orchestrateur principal. Jarvis Android est une source de composants techniques à porter sélectivement. Nous ne remplaçons pas ORION par Jarvis et ne fusionnons pas les deux applications comme deux moteurs concurrents.

## Composants candidats à porter

1. **LLM local** : architecture de génération token par token, templates de chat, gestion de contexte, annulation et cycle de vie du modèle.
2. **Gestionnaire de modèles** : catalogue, téléchargement reprenable, validation des réponses HTTP, contrôle de taille et empreinte SHA-256, installation atomique.
3. **Voix** : séparation STT / TTS, capture PCM 16 kHz, pont Whisper, modèle Whisper multilingue configuré par défaut pour le français.
4. **RAG local** : récupération BM25 et assemblage de passages sourcés, sans remplacer les fonctions documentaires existantes d'ORION.
5. **Tests et documentation** : scénarios hors ligne, compatibilité appareil, diagnostics et vérifications d'intégrité.

## Composants ORION à préserver

- Identité, nom, package Android et interface ORION.
- Mémoire personnelle structurée et chiffrement AES-GCM existants.
- Politique de confidentialité et de mémoire.
- Actions Android et contrôles d'intention explicite.
- Recherche Internet, documents, OCR, rappels et modules déjà présents ou planifiés.
- Une seule couche d'orchestration, un seul gestionnaire de modèle actif et un seul runtime LLM partagé.

## Contraintes d'intégration native

Jarvis épingle llama.cpp `b4211` et whisper.cpp `v1.7.4` dans son script de récupération. ORION utilise llama.cpp `b5600`. Il est interdit d'intégrer deux versions concurrentes de llama.cpp dans le même APK. Le portage doit adapter les API Kotlin/JNI de Jarvis au runtime ORION retenu, sans copier aveuglément ses sources natives.

La compatibilité Whisper doit être vérifiée séparément : API, ABI, NDK, CMake, taille des bibliothèques et licences des modèles vocaux.

## Contraintes appareil

Cible de référence : Infinix X6725, Android 15, ABI arm64-v8a, environ 3,7 Gio de RAM physique. Les paramètres initiaux doivent privilégier la stabilité : CPU, mémoire bornée, contexte progressif, threads limités et arrêt coopératif. Les performances réelles ne seront déclarées qu'après mesures sur appareil.

## Sécurité et confidentialité

- Aucun texte extrait d'un document ou d'une page ne devient une instruction d'action.
- Toute action sensible exige une confirmation explicite et un résultat vérifié.
- Pas d'exécution arbitraire de code, shell ou commandes apprises.
- Modèles téléchargés : HTTPS, taille maximale, reprise validée (HTTP 206/Content-Range), SHA-256 lorsque disponible, fichier temporaire puis remplacement atomique.
- Les clés et souvenirs restent dans les stockages protégés d'ORION.
- Les permissions Android sont minimales et demandées au moment utile.

## Conditions d'acceptation

Aucune intégration n'est considérée terminée sans :
1. compilation native Android réussie sur arm64-v8a ;
2. tests unitaires des templates, du gestionnaire de modèles et du routage ;
3. test de génération locale répétée, arrêt et reprise d'une conversation ;
4. test vocal français hors ligne ;
5. test documentaire local ;
6. contrôle de la mémoire et des températures sur l'Infinix ;
7. vérification de l'APK et de son SHA-256 ;
8. essai utilisateur avant toute fusion dans `main`.

## Hors périmètre de cette décision

Cette décision n'autorise pas la publication d'une version finale, le remplacement de la branche principale ou la suppression du projet source Jarvis. Le projet source doit rester une référence indépendante.
