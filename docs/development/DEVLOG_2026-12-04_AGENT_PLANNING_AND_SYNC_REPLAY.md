# Journal — planification Master Agent et anti-rejeu durable

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`

## Planification des agents

- Ajout de `OrionAgentPlanBuilder`, planificateur déterministe et prudent.
- Les demandes explicites de rappel/mémoire ajoutent une tâche `memory`.
- Les demandes explicites de recherche Web ajoutent une tâche `research`.
- Une tâche finale `conversation` dépend de toutes les tâches de récupération.
- Le CORE expose `orchestrateRequest`, qui construit le plan et l'exécute uniquement si un Master Agent réel a été injecté.
- Les requêtes ordinaires ne déclenchent pas artificiellement de tâches de mémoire ou de recherche.
- Tests couvrant le plan multi-spécialistes, la conversation simple, l'intégration mémoire+Web+modèle, l'absence d'agent configuré et les entrées invalides.

Fichiers :
- `android-app/app/src/main/java/com/orion/assistant/core/OrionAgentPlanBuilder.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionAgentPlanBuilderTest.kt`

Commits :
- `8283bd47a6450ec7dba20ef657f98ceeaecec2fa` — planificateur déterministe.
- `d3354dafd6b8c3ad1b5c63162de1525daebaa4b0` — point d'entrée CORE.
- `c5eb43422d9034022361a20e59da989eb297efa4` — tests d'intégration.

## Synchronisation — anti-rejeu persistant

- Le précédent `ReplayGuard` conservait son état uniquement en mémoire ; un redémarrage réinitialisait les compteurs.
- Ajout d'une table SQLite `replay_sequences` et d'une mise à jour transactionnelle du plus haut numéro accepté par appareil/session.
- Ajout de `SQLiteReplayGuard`, compatible avec le contrat `ReplayGuard` attendu par le vérificateur et le handler HTTPS.
- Tests : séquence monotone, doublon, ordre régressif, entrées invalides et reprise après fermeture/réouverture de la base.

Fichiers :
- `termux-runtime/orion_sync_inbox.py`
- `termux-runtime/tests/test_orion_sync_inbox.py`
- `termux-runtime/tests/test_orion_sync_protocol.py`
- `docs/PART_IV_MULTI_DEVICE_ENGINE_34_HTTPS_INTEGRATION.md`

Commits :
- `98c3d927375f544ee447b90273f3452c3a419e33` — état anti-rejeu durable.
- `2c6656c042c84328406153c04a81a97ba92803dd` — tests de persistance.
- `9dd5aefb6585eb44c73e7f7efb8da4671e281797` — tests de séquence du garde mémoire.
- `feddeca6d3a06fac5d0b1482f1e6856c28b562eb` — correction syntaxique du validateur ReplayGuard.

## Résultat CI observé avant ce lot

- Run `47282391245` : échec du lot Python de synchronisation, dû à une séquence littérale `\\n` insérée dans `orion_federation.py`, provoquant une `SyntaxError` à la ligne 66 et l'échec d'import de trois modules de test.
- La syntaxe a été corrigée dans `feddeca`.
- Run `47282825717` : lancé pour la validation des modifications de code incluant les corrections, les tests de planification et les tests anti-rejeu ; résultat encore en attente lors de la rédaction.
- Aucune validation APK ou sur appareil n'est revendiquée pour ces nouveaux lots tant que ce run n'a pas terminé.

## Limites et prochaine étape

Le planificateur est volontairement déterministe : il ne remplace pas encore un planificateur LLM général. Le garde SQLite est persistant mais son stockage local et son intégrité doivent être protégés par l'hôte de production. Les certificats TLS/mTLS, clés privées, registre de confiance persistant, intégration de l'ACK et synchronisation bidirectionnelle Android/PC restent à intégrer et tester.


## Validation finale du lot — run 374

- Workflow : `47283176870` — conclusion `success`.
- Étapes réussies : syntaxe shell, 17 tests Python de synchronisation, `:android-app:app:testDebugUnitTest`, `:android-app:app:assembleDebug`, vérification du fichier APK et téléversement.
- APK Debug produit : `android-app/app/build/outputs/apk/debug/app-debug.apk`.
- Artefact GitHub Actions : `ORION-validation-374`, ID `15815709243`.
- Lien artefact : https://github.com/lukebaemmanuel7-jpg/ORION-ULTIMATE/actions/runs/47283176870/artifacts/15815709243
- Cette preuve concerne une compilation Debug CI et des tests automatisés ; elle ne vaut pas validation Android instrumentée ni validation sur l'Infinix physique.
