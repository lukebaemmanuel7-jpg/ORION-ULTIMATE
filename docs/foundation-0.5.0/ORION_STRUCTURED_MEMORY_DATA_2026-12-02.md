# ORION — mémoire structurée persistante raccordée au DATA (2026-12-02)

## Réalisation
- Ajout de `OrionStructuredMemoryFileRepository` dans l'application Android.
- Journal durable : `filesDir/data/memory/facts.tsv`.
- Chaque fait conserve son identifiant, sujet, prédicat, valeur, contenu, provenance,
  horodatage, confiance et tags ; encodage Base64URL pour préserver Unicode et tabulations.
- Rechargement automatique de l'index au démarrage.
- Recherche hybride via `OrionIntelligentMemory` (lexicale tant qu'aucun fournisseur
  d'embeddings concret n'est injecté).
- Détection des doublons et contradictions réutilisée.
- Écriture synchronisée sur disque ; si l'append échoue, l'index mémoire est restauré
  à son état précédent au lieu de prétendre que le fait est enregistré.
- `MainActivity` instancie ce dépôt depuis le DATA, l'injecte dans `OrionCore` et
  utilise ce dépôt pour les commandes explicites « mémorise », « retiens », etc.

## Fichiers et commits
- `OrionStructuredMemoryFileRepository.kt` — commit `b1175d459603df2b6ce50c9ff99516e28abfdf46`.
- `MainActivity.kt` — commit `574ba0ac6a535d3c4fde6df722e585725615f76a`.
- Test JUnit `OrionStructuredMemoryFileRepositoryTest.kt` — commit
  `e048c99bfc235276851e45bbee139e5e0228cd02`.
- Rollback sur échec d'écriture — commit `ffafbacdc561c749c448f848b49bb8cabf601113`.

## Validation
- PASS : test Kotlin autonome exécuté avec `kotlinc` sur la logique d'adaptation :
  rechargement après redémarrage, recherche, déduplication et contradiction.
- PASS : test a confirmé deux faits récupérés après redémarrage et un conflit détecté.
- NOT RUN : suite JUnit/Gradle complète.
- NOT TESTED : compilation APK et test sur Infinix X6725.
- NOT DONE : chiffrement au repos du journal ; ce fichier reste dans le stockage privé
  de l'application et n'est pas encore protégé par une couche Android Keystore.
- NOT DONE : embeddings sémantiques ; aucun modèle d'embeddings concret n'est connecté.

## Portée exacte
La mémoire structurée est désormais persistée dans le DATA et injectée dans le CORE.
Cela ne rend pas la synchronisation multi-appareils ni le chiffrement actif opérationnels.
Les contradictions sont signalées par l'API mémoire, mais aucune résolution automatique
n'écrase un fait antérieur.
