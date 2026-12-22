# ORION ULTIMATE — audit d'intégration 0.8.2-dev

Date : 20 novembre 2026

## Base retenue

La base Android de travail est l'archive `ORION_ULTIMATE_0.8.0_MEMORY_CONTROL.zip` (324 entrées), versionnée ici en `0.8.2-dev`. Elle fournit une application Android native `com.orion.assistant`, `compileSdk 35`, `minSdk 26`, Java 17, Kotlin 2.0.21, AGP 8.7.3, NDK 27.0.12077973, CMake 3.22.1 et llama.cpp épinglé sur `b5600`.

Cette branche vise l'exécution Android locale, sans serveur Termux à l'exécution. Le moteur GGUF est intégré via JNI; le modèle GGUF doit toutefois être importé par l'utilisateur. Le service vocal dépend du moteur de reconnaissance vocale hors ligne Android disponible sur l'appareil.

## Sources retrouvées dans la bibliothèque

- Série ORION-Ultime 1.0 à 1.18 : anciennes générations Python/Web.
- ORION ULTIMATE 2.0 à 2.4 : évolution du moteur Termux/Python.
- ORION 3.0 alpha et 3.0.1 : serveur local, mémoire, recherche, documents, Qwen/llama.cpp et planification de tâches.
- ORION Android 0.6.1/0.7.0/0.8.0 : évolution Android native et fusion Open Jarvis.
- APK archivés jusqu'à `0.9.22`, dont les sources correspondantes n'ont pas été retrouvées dans le même lot.
- Archives V1.6, Open Jarvis, Jarvis Android et ORION CONTROL 1.0/2.0.

Les APK 0.9.x sont des binaires de référence, pas des sources modifiables. L'archive Android 0.8.0 est la source complète la plus récente identifiée dans cet audit.

## Travaux appliqués dans cette copie

1. Ajout d'un écran « RECHERCHE WEB » dans l'activité Compose principale.
2. Raccordement de cet écran à `WebSearchClient`, sur exécution explicite et avec résultats limités aux liens HTTPS validés.
3. Ajout du module dans le catalogue des pages du tableau de bord et dans l'éditeur de modules.
4. Version source portée à `0.8.2-dev`, `versionCode=16`.
5. Remplacement des tests d'intégration Android 0.6.1 obsolètes par des contrôles adaptés à l'architecture Compose 0.8.x.
6. Ajout de tests statiques pour les composants du manifeste, le transport HTTPS et les garde-fous d'accessibilité.
7. Exclusion des bases SQLite historiques personnelles de la copie de travail. Les tests restent verts sans ces bases.

## Résultats exécutés

- `python -m compileall -q legacy/python_reference` : réussi.
- `python -m pytest -q` : **46 tests réussis, 4 sous-tests réussis**.
- `ORION-ULTIMATE-3.0.1-TERMUX-CORRECTIF.zip` : archive ZIP valide; `compileall` réussi; **6 tests réussis**.
- `ORION_V1.6_TEST_COMPLET.zip` : archive ZIP valide; 114 sources Python compilables; 5 erreurs syntaxiques détectées uniquement dans d'anciens fichiers de sauvegarde sous `backups/`.
- `ORION_CURRENT_SOURCE.tar.gz` : 118/123 fichiers Python compilables; les 5 erreurs sont dans des fichiers de sauvegarde historiques sous `backups/`.
- Les archives sources vérifiées passent leur contrôle d'intégrité ZIP.

## Défauts et limites encore ouverts

1. Aucun Gradle, Android SDK, NDK, `sdkmanager`, `adb` ni Gradle Wrapper n'est disponible dans l'environnement d'audit. L'APK 0.8.1-dev n'a donc pas été compilé ici.
2. Aucune compilation Kotlin complète ni compilation C++/JNI contre Android NDK n'a été effectuée.
3. Aucun chargement/inférence d'un GGUF réel n'a été exécuté dans cet environnement.
4. Aucun test de l'APK sur l'Infinix X6725/Android 15 n'a été effectué.
5. Les limites RAM/thermiques sur l'appareil restent à mesurer; le profil de génération doit rester prudent.
6. La recherche Web nécessite une connexion réseau et dépend du HTML DuckDuckGo; son fonctionnement doit être vérifié sur réseau réel.
7. La disponibilité de la reconnaissance française hors ligne dépend du moteur de reconnaissance installé par Android.
8. Les fonctions Open Jarvis avancées (accessibilité, overlay, MCP, vision, automatisations) restent optionnelles, certaines ne sont pas raccordées à un parcours utilisateur complet et ne doivent pas être présentées comme universellement opérationnelles.
9. L'APK 0.9.22 est présent dans la bibliothèque mais la source exacte de cette version n'a pas été retrouvée. Ne pas supposer qu'il correspond à la source 0.8.0.
10. Les branches Termux 3.0.1 et Android 0.8.1-dev restent des cibles distinctes : Termux est utile pour comparer et récupérer des modules, mais l'architecture de livraison cible reste Android autonome.

## Sécurité et confidentialité

- Le manifeste Android désactive le trafic HTTP en clair.
- La mémoire Android utilise AES-GCM avec Android Keystore.
- Les contrôles d'accessibilité de saisie et de clic sont appliqués dans le service Android; les opérations sensibles doivent rester manuelles ou soumises à une confirmation explicite.
- Les bases SQLite de l'ancienne branche Python 3.0 ne sont pas réputées chiffrées; elles ont été mises à l'écart de la copie de travail.
- Les données personnelles, bases historiques, caches et fichiers de compilation ne font pas partie du paquet de travail assaini.

## Conclusion

La recherche Web est maintenant raccordée à l'interface Compose principale et la suite de contrôles source est verte. La version a progressé vers **0.8.2-dev — non compilée et non validée sur appareil**.

## Correctifs supplémentaires 0.8.2-dev

- Import GGUF plafonné à 2 Go sur cette version mobile, avec contrôle de la taille réelle pendant la copie.
- Réserve de stockage de 512 Mo vérifiée avant et pendant l'import; le modèle actif n'est remplacé qu'après validation complète du fichier temporaire.
- Paramètres llama.cpp corrigés : `n_batch=1024` permet d'accepter un prompt complet dans la limite du contexte; `n_ubatch=128` borne les micro-batches.
- Nom de l'artefact CI aligné sur `ORION-ULTIMATE-0.8.2-DEV-APK`.
- Suite de tests enrichie avec deux contrôles statiques dédiés à ces protections.

Les tests Termux 3.0.1 ont également été exécutés depuis leur répertoire de projet : **6 tests réussis**. Les 13 XML Android et le workflow YAML sont valides. La prochaine porte technique est la compilation CI Android/NDK, puis l'installation et les tests réels sur l'Infinix.
