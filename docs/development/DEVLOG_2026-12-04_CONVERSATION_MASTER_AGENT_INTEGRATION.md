# Journal de développement — orchestration du pipeline conversationnel

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`  
Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`

## État constaté avant modification

- `MainActivity` injecte déjà les dépôts de mémoire/connaissances, la recherche multi-fournisseurs, le routeur de modèles et un `OrionMasterAgent` doté des spécialistes réels `memory`, `research` et `conversation`.
- `OrionKnowledgeCapabilities` expose déjà la recherche persistante et l'écriture soumise à autorisation et confirmation.
- Le pipeline `OrionCore.respond` récupérait déjà le contexte, la mémoire, les connaissances locales et les sources Web, mais exécutait directement la préparation puis le modèle, sans faire passer cette séquence par le moteur Master Agent.

## Modifications réalisées

1. `OrionCore.respond` exécute maintenant un plan Master Agent isolé par requête :
   - spécialiste `context-retrieval` : contexte borné, mémoire, connaissances locales, recherche Web si nécessaire, déduplication et persistance des sources retenues ;
   - spécialiste `response-generation` : ne lance le modèle qu'après la réussite de l'étape de récupération et lui transmet le contexte préparé.
2. L'état mutable est local à chaque appel de `respond`, pour éviter le partage accidentel de contexte entre conversations concurrentes.
3. Le comportement distingue toujours :
   - entrée vide ;
   - modèle indisponible (réponse de secours explicite) ;
   - erreur du fournisseur ou de l'orchestration.
4. Quatre tests couvrent le contexte transmis, la mémoire, les connaissances locales et Web, la persistance des sources retenues, l'indisponibilité du modèle et les erreurs du fournisseur.

## Défaut découvert et corrigé par le test

La première exécution CI a détecté un défaut dans la fusion des connaissances : le même ensemble de déduplication était réutilisé après le filtrage local, ce qui écartait à tort les résultats locaux de la liste finale. Le correctif utilise un nouvel ensemble pour dédupliquer la liste fusionnée. Le test vérifie explicitement que les éléments locaux et Web sont tous deux transmis au modèle et retournés comme références.

## Fichiers et commits

- `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt`
  - `faba44d0608bfd6e8df0336ca6df7a2c7fac999d` — orchestration du pipeline conversationnel.
  - `c79f2a44f4a2d04a0f4fa33b7a4f595ca8826190` — correction de la déduplication locale/Web.
- `android-app/app/src/test/java/com/orion/assistant/core/OrionCoreConversationOrchestrationTest.kt`
  - `5cfa7f644f68f0aa32990a65deb9313b18e20558` — tests du pipeline Master Agent.

## Validation CI

- Run `47282085305` (commit `5cfa7f6`) : échec du test `retrievesConversationMemoryAndKnowledgeBeforeCallingModel` ; 76 tests exécutés, 1 échec. La cause était la déduplication qui supprimait les connaissances locales.
- Le correctif est inclus dans `c79f2a4`.
- La branche a ensuite reçu des commits complémentaires de validation du protocole de synchronisation ; run `47282391245` (commit `c5919792e2db6a42331a45e72048cca927efb6b3`) en cours lors de la rédaction. Son résultat doit être contrôlé avant de déclarer le lot testé.
- La compilation APK de ce nouveau lot n'est pas encore confirmée.
- Validation sur appareil réel : non effectuée.

## Limites restantes

- Le plan conversationnel interne est déterministe et comporte deux étapes fixes ; il ne s'agit pas encore d'un planificateur général capable de décomposer librement toute demande en plusieurs domaines.
- Le Master Agent applicatif possède des spécialistes réels, mais l'exécution de plans généraux dépend encore de la construction du plan par un appelant.
- La récupération lexicale de la mémoire et des connaissances ne remplace pas une recherche sémantique lorsque le fournisseur d'embeddings n'est pas configuré.
- Les fichiers d'historique et de connaissances du DATA restent app-privés mais non chiffrés par `OrionFileDataStore`; le journal de mémoire structurée utilise séparément Android Keystore. Le chiffrement des fichiers DATA et sa compatibilité avec les sauvegardes portables restent un chantier de sécurité.

## Prochaine action

Examiner le résultat du run `47282391245`. Si tous les tests passent, poursuivre par le chiffrement des fichiers DATA avec migration non destructive et sauvegarde portable compatible, puis par la synchronisation multiplateforme et les tests de reprise.
