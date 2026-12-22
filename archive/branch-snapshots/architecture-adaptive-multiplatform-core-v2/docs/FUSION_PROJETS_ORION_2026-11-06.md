# Fusion des bases ORION — 2026-11-06

## Base active
La racine de ce dépôt est le projet Android `com.orion.assistant` issu de `ORION-ULTIMATE-main.zip`, corrigé et enrichi avec les composants Android portés depuis Alpha03 et les changements récents llama.cpp/GGUF. Cette racine est la seule cible de compilation Android.

## Apports Alpha03 conservés
Les modules Python utiles (conversation, intentions, recherche hybride, documents, mémoire, tâches, rappels, sécurité, diagnostics et profil) ainsi que les tests et documents d'origine sont conservés dans `legacy/python_reference/`. Ils servent de référence de migration et ne sont PAS exécutés par l'APK. Le prototype web est archivé dans `legacy/web_prototype/` comme référence visuelle/fonctionnelle, sans dépendance runtime.

## Décisions de fusion
- Identifiant Android unifié : `com.orion.assistant`.
- Le moteur actif visé est natif Android + llama.cpp/GGUF; aucune dépendance Termux/Python/serveur à l'exécution.
- Les composants Android Alpha03 `LocalMemoryStore`, `NativeOrionEngine` et `VoiceService` sont intégrés dans la source active, puis adaptés au package unifié.
- Les fonctions Python historiques sont conservées séparément pour éviter de prétendre qu'elles sont déjà portées en Kotlin.
- Les bases de données personnelles, historiques, sauvegardes et fichiers de secrets de l'archive Alpha03 ne sont pas recopiés dans le projet actif.
- Le modèle GGUF reste importé séparément par l'utilisateur; aucun modèle volumineux n'est embarqué dans l'APK.

## À terminer avant de déclarer ORION opérationnel
1. Compiler l'APK et résoudre toute incompatibilité Kotlin/JNI/NDK avec llama.cpp b5600.
2. Tester chargement et génération sur un GGUF instruct réel, puis mesurer RAM/latence sur l'Infinix X6725.
3. Porter proprement les fonctions prioritaires des modules Python vers Kotlin (recherche documentaire, mémoire avancée, tâches/rappels, diagnostics).
4. Ajouter chat template adapté au modèle, streaming et annulation.
5. Tester permissions, service vocal et cycle de vie sur Android 15.
6. Compléter tests unitaires/instrumentés et documentation.

## État de validation
Fusion des sources effectuée; vérifications statiques partielles seulement. Cette fusion ne signifie ni compilation réussie, ni test appareil, ni fonctionnement IA confirmé.

## Vérifications après fusion
- 85 fichiers historiques de référence copiés initialement, auxquels s'ajoutent les sources Android Alpha03 nécessaires aux tests historiques.
- 68 fichiers Python historiques compilés syntaxiquement : aucune erreur.
- Manifeste Android et styles XML : parsing valide.
- Tests historiques : 31 réussis, 4 sous-tests réussis; 2 tests de données désélectionnés car les bases/catalogues et données de projets personnelles n'ont volontairement pas été copiés dans cette fusion.
- Les tests Android historiques sont conservés comme référence; ils ne valident pas la compilation de la nouvelle application ni son moteur GGUF.
