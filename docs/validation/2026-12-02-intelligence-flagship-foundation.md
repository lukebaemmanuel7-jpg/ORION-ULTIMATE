# ORION — pilier fondateur intelligence conversationnelle (2026-12-02)

## Décision produit confirmée

Les 50 capacités de la Phase 1 et les 14 sous-capacités de la Phase 2 constituent le premier pilier fonctionnel d'ORION. Elles doivent être réellement possédées par ORION, raccordées aux parcours d'exécution et validées par des tests. Les 14 sous-capacités sont des fonctionnalités de première classe, pas une décoration documentaire ni une simple grille d'évaluation.

Les comportements observables d'assistants avancés comme ChatGPT servent de référence fonctionnelle. ORION doit les réimplémenter dans sa propre architecture, sans prétendre accéder au code ou aux composants propriétaires. Les capacités propres à ORION (offline-first, DATA exportable/chiffrée, adaptation aux ressources, outils autorisés et coopération facultative entre appareils) doivent être préservées. Les domaines supplémentaires passent après ce socle.

## Première intégration de code

- Ajout de `OrionIntelligencePipeline`, analyse déterministe et offline-first des requêtes.
- Reconnaissance initiale des intentions : salutation, explication, comparaison, analyse, planification, mémorisation, action, information, demandes multiples et inconnu.
- Normalisation de formulations françaises familières courantes, notamment « c koi » et « qcq », ainsi que des espaces, accents et apostrophes.
- Décomposition initiale de demandes explicitement séquencées (point-virgule, puis, ensuite, et aussi, par ailleurs), avec limite de sous-tâches.
- Adaptation initiale de la profondeur : rapide, standard ou approfondie selon la longueur, le nombre de tâches et les marqueurs de complexité.
- Détection de formulations explicites de correction de l'assistant.
- Détection prudente de références non résolues (« explique ça », « fais-le ») lorsqu'aucun contexte antérieur n'existe ; le CORE demande une précision plutôt que d'inventer le référent.
- Raccordement à `OrionCore.respond()` : chaque requête envoyée au modèle transporte désormais une analyse structurée. Les cas de référence clairement manquante produisent l'état `CLARIFICATION_REQUIRED` sans appeler le modèle.

## Tests ajoutés

- Formulation familière équivalente.
- Reconnaissance d'une intention de comparaison.
- Décomposition d'une demande multiple.
- Clarification en absence de contexte et absence de clarification si le contexte existe.
- Signal de correction et adaptation de profondeur.
- Vérification que le CORE n'appelle pas le modèle pour une référence non résolue.
- Vérification que la passerelle modèle reçoit l'analyse structurée.


## Deuxième tranche — continuité conversationnelle

- Analyse des relances et formulations de suivi (par exemple « Et pour la sécurité ? », « à ce sujet », « par rapport à ça »).
- Résolution du référent conversationnel vers le dernier message utilisateur pertinent, transmis explicitement dans `OrionRequestAnalysis.contextualReference`.
- Ajout du signal `isFollowUp` dans l'analyse structurée fournie à la passerelle du modèle.
- Correction d'un cas limite : un message antérieur de l'assistant seul ne constitue plus un contexte utilisateur suffisant pour résoudre « fais ça » ; ORION demande alors une précision.
- Quatre tests supplémentaires couvrent la résolution du dernier message utilisateur, l'absence de faux contexte lorsqu'il n'y a que des messages de l'assistant, la reconnaissance de « Bonjour ORION » et la transmission effective du référent conversationnel à la passerelle du modèle.

Commits supplémentaires :
- `cee7afeafa2c161aa02c9e63bf5ca8493f51abeb` — résolution contextuelle des relances.
- `0711f9816c7bee8198b8691a68f6fe71ecc3145f` — tests de continuité conversationnelle.
- `51591ff02738ba6a1740719bdb5ff51d0ef42fbf` — tests du salut ORION et du transfert de contexte au modèle.

Ces changements sont commités. L'exécution des tests et la compilation restent à confirmer par CI ; aucun test sur appareil n'a été effectué.

## Limites explicites

- Cette livraison est une première tranche opérationnelle, pas l'achèvement des 50 capacités et 14 sous-capacités.
- L'analyse lexicale est déterministe et volontairement limitée ; elle ne remplace pas le modèle linguistique local.
- La détection générale des contradictions, l'autocorrection complète, l'argumentation robuste, les suggestions pertinentes et l'exécution fiable de toutes les tâches multiples nécessitent des intégrations et tests supplémentaires.
- La décomposition identifie les sous-tâches, mais ne prétend pas les exécuter automatiquement.
- Les tests ont été ajoutés mais leur exécution, la compilation APK et le test sur Infinix restent à confirmer par CI/appareil.

## Traçabilité Git

- Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`
- Branche : `integration/orion-all-capabilities-20261202`
- Base `main` conservée ; aucune fusion effectuée.
- Commits de cette tranche :
  - `bc2cc40e29a22e738fa66a036a0ec6e46fe9fc57` — pipeline d'analyse.
  - `5bb69fec931f797eda53a71b5da3f428f7048896` — raccordement au CORE.
  - `d9a9c61cbd5cd255511a33d53aec264c63b8ad58` — tests.
  - `fa7b8723439b1ef1c4a347a4e0f0f0907284167e` — référentiel marqué comme pilier fondateur.
- Statut : code commité PASS ; tests ajoutés PASS ; exécution tests/Gradle/APK PENDING ; validation Infinix NOT TESTED ; main NOT MERGED.

## Troisième tranche — détection de contradictions mémoire raccordée au CORE

- Le moteur de mémoire structurée savait déjà repérer des faits contradictoires, mais cette information n'était pas transmise au modèle conversationnel.
- Ajout du contrat `OrionConflictAwareMemoryRepository` et du type `OrionMemoryConflict`.
- `OrionCore.respond()` demande à l'adaptateur mémoire les conflits pertinents pour la requête, avec une limite contrôlée et un repli sûr vers une liste vide si le dépôt ne prend pas en charge cette capacité.
- `OrionModelRequest.memoryConflicts` transporte maintenant les deux valeurs en conflit et leurs sources jusqu'à la passerelle du modèle.
- `AndroidEncryptedOrionMemoryRepository` implémente le contrat : il sélectionne les conflits à partir des faits retrouvés par la recherche mémoire, plutôt que d'exposer indistinctement toute la mémoire.
- Test ajouté : vérifie que le CORE transmet effectivement les valeurs contradictoires à la passerelle modèle.

Limites : détection fondée sur les oppositions actuellement reconnues par `OrionIntelligentMemory` ; elle ne constitue pas une détection universelle de contradictions en langage naturel. La réponse finale doit encore interpréter ces éléments correctement via le modèle. L'exécution du test, la compilation et la validation sur appareil restent à confirmer.

Commits de cette tranche :
- `8d80b6ac8451eaa051aa4d0e6fe28d5e5d19d4f3` — contrat de conflits et transmission CORE → modèle.
- `18bef0ae1fba17ac3539979567cc6ff9365ac5cb` — adaptateur mémoire Android chiffré.
- `a42f421c1239d281e935574ccc152bf667e0bc4b` — test du transfert des conflits.

Statut de cette tranche : code commité PASS ; test ajouté PASS ; exécution CI PENDING ; compilation APK PENDING ; validation Infinix NOT TESTED ; aucune fusion dans `main`.

## Quatrième tranche — divulgation obligatoire des conflits dans la réponse

- Le CORE ne se contente plus de transmettre les contradictions au modèle : il les signale également dans la réponse finale.
- Si des conflits mémoire pertinents existent, ORION ajoute un avertissement explicite avant la réponse du modèle, présente les deux valeurs et leurs sources, et précise qu'aucune ne doit être considérée comme confirmée sans vérification.
- La règle s'applique aussi aux réponses de repli et aux erreurs du fournisseur, afin qu'une indisponibilité du modèle ne masque pas le conflit.
- Le message normal du modèle reste conservé après l'avertissement ; sans conflit, la réponse n'est pas modifiée.
- Deux tests supplémentaires vérifient la divulgation même lorsque le modèle choisit une valeur, et l'absence d'avertissement en l'absence de conflit.

Limites : l'avertissement est une garde de transparence, pas une résolution automatique du conflit. La validation de la valeur actuelle doit venir d'une source fiable ou d'une confirmation explicite. Les conflits exposés restent ceux que l'adaptateur mémoire sait relier à la requête.

Commits de cette tranche :
- `cdb1a590d0cdf1f5f6ef8e1337e53c0446294f8c` — divulgation des conflits dans les réponses CORE.
- `5044664871d6c8226e3a168acd5bed0c1ae6772f` — correction du formatage de l'avertissement.
- `f5810001997bb2722279638659724f664bde9c9c` — tests de divulgation.

Statut : code et tests commités PASS ; exécution CI PENDING ; compilation APK PENDING ; validation Infinix NOT TESTED ; aucune fusion dans `main`.


## Cinquième tranche — contexte explicite pour les demandes de correction

- Le signal lexical de correction existait déjà, mais il n'identifiait pas la réponse antérieure que le modèle devait réexaminer.
- `OrionRequestAnalysis` expose maintenant `previousAssistantAnswer` : dernière réponse non vide de l'assistant, limitée à 1 600 caractères, uniquement lorsqu'une formulation de correction est détectée.
- Le champ est transmis avec l'analyse structurée dans `OrionModelRequest.analysis` ; la passerelle peut ainsi distinguer une correction d'une demande ordinaire et réexaminer explicitement la réponse ciblée.
- Deux tests ajoutés : transfert de la réponse précédente au modèle lors d'une correction et absence de cible de correction pour une requête ordinaire.

Limites : ORION fournit désormais le bon contexte, mais ne valide pas lui-même la correction factuelle. La qualité de la nouvelle réponse dépend encore du modèle connecté et de ses sources. Les tests viennent d'être ajoutés ; leur exécution CI est à vérifier sur le nouveau commit. Pas de validation appareil.

Commits :
- `f974fe99463fb5485b0f820283318dba6e6ecd14` — champ de réponse précédente dans l'analyse.
- `3dc283660b5938096e53af8aa31d701cd0baa3cf` — tests de transfert du contexte de correction.

Statut : code et tests commités PASS ; exécution CI PENDING ; compilation APK PENDING ; validation Infinix NOT TESTED ; aucune fusion dans `main`.


## Sixième tranche — clarification française sans faux positifs

- La CI du commit précédent a révélé un défaut réel : la règle de clarification traitait « explique le réseau » et « explique la télécommunication » comme des pronoms sans référent, car elle s'arrêtait à l'article « le/la » sans vérifier la suite.
- La règle exige désormais que la formulation se termine par le pronom isolé. Un complément nominal (« explique le réseau ») poursuit le traitement normal ; une commande réellement incomplète (« explique-le », « fais ça ») demande toujours une précision.
- Ce correctif rétablit également le parcours de récupération des connaissances Web, qui était court-circuité par cette clarification erronée.
- Test de régression ajouté pour les formulations « explique le réseau », « explique la télécommunication », « explique-le » et « fais ça ».

Validation de la CI précédente (run 46840601280, commit 63825c74bc4bd20afd846ba19a88d53cc505baee) :
- 79 tests exécutés ; 2 échecs.
- OrionIntelligencePipelineTest.coreDoesNotAddConflictNoticeWhenMemoryHasNoConflict échouait parce que « Explique le réseau » était mal classé comme référence manquante.
- OrionCoreKnowledgePersistenceSmokeTest.knowledgePersistenceAndRetrievalFallback échouait pour la même cause avec « explique la télécommunication » ; le CORE retournait avant la recherche et la persistance des connaissances.
- Compilation Kotlin réussie dans ce run ; la tâche de tests a échoué et la compilation APK a été ignorée.
- Le correctif ci-dessus traite la cause commune. La confirmation finale dépend du nouveau run CI.

Commits :
- 8d3b699d4faa0e03338ea7ec0cfdec7e7921bd6f — correction de la règle de clarification.
- 3ad92a4451665961eb7c11b8ee4aba79d1a29c6c — test de régression.

Statut de cette tranche : code commité PASS ; tests de régression ajoutés PASS ; exécution CI du correctif PENDING ; APK et validation Infinix NOT TESTED ; aucune fusion dans main.

## Septième tranche — exécution réelle du contexte de correction dans la passerelle Termux

- Le contrôle CI de la sixième tranche est maintenant terminé avec succès : run 46841776145, étapes « Run all JVM unit tests », « Assemble debug APK » et « Verify APK » toutes réussies.
- Le signal de correction et la réponse antérieure étaient déjà transmis dans l'analyse, mais l'adaptateur Termux/Qwen ne les exploitait pas dans son prompt système. La correction était donc incomplète côté modèle.
- Ajout de `correctionDirective(analysis)` dans le pipeline : une correction explicite demande au modèle de réexaminer les faits et le raisonnement, sans défendre automatiquement sa réponse précédente. La réponse ciblée est jointe comme élément à vérifier, jamais comme vérité.
- La directive est maintenant injectée dans le prompt système de `TermuxQwenModelGateway`, avec une limite de 2 200 caractères ; la réponse précédente reste limitée à 1 600 caractères.
- Test ajouté : vérifie la transmission de la réponse erronée, l'instruction de ne pas la considérer comme vérité et l'absence de directive pour une demande ordinaire.

Commits :
- `9c47ec33b33ea0d675a582c19cffed483deb856d` — directive de correction dans le pipeline.
- `87f063e88ed5a87e057a084879b454aa70f9be3e` — test de la directive.
- `162d3c85a4b743abc5d2f20eb99db792953045f6` — application dans la passerelle Termux/Qwen.

Validation :
- Sixième tranche : CI PASS (run 46841776145, commit `687493f7db7486a67d55d9b63d7469ec024fa7b4`), tests JVM + assemblage APK debug + vérification APK réussis.
- Septième tranche : code et test commités PASS ; nouvelle CI à exécuter/contrôler ; test sur Infinix NOT TESTED.
- Aucun changement sur `main`, aucune fusion.

## Mise à jour de validation — correction du prompt et intégration multi-tâches

### Septième tranche — correction réellement appliquée au modèle
- Le pipeline construit une directive de correction à partir du signal lexical et de la dernière réponse de l'assistant (maximum 1 600 caractères).
- La passerelle Termux/Qwen injecte cette directive dans le prompt système (maximum 2 200 caractères) : réexaminer les faits et le raisonnement, ne pas défendre automatiquement la réponse précédente et ne pas la traiter comme une vérité.
- Correctif complémentaire : import explicite de `OrionIntelligencePipeline` dans l'adaptateur Android.
- Test couvrant la présence de la réponse précédente, l'avertissement de non-fiabilité et l'absence de directive pour une demande ordinaire.

### Huitième tranche — consignes d'exécution des demandes multiples
- Le pipeline produit désormais une directive lorsque l'intention est `MULTIPLE), avec chaque sous-tâche conservée dans l'ordre détecté et limitée à six éléments / 500 caractères par tâche.
- La passerelle Termux/Qwen injecte cette liste au modèle et lui demande de traiter toutes les tâches dans l'ordre, de répondre distinctement à chacune et de ne jamais prétendre avoir exécuté une action externe qui n'a pas été réalisée.
- La passerelle transmet également le sujet de référence des relances conversationnelles et le niveau de raisonnement calculé (QUICK/STANDARD/DEEP).
- Test ajouté pour vérifier que les trois tâches d'un exemple sont toutes présentes dans l'ordre et qu'aucune directive multi-tâches n'est produite pour une demande simple.
- Limite : cette tranche orchestre la réponse du modèle en une génération structurée ; elle ne lance pas encore chaque sous-tâche comme une exécution CORE indépendante et ne déclenche pas d'actions externes.

Commits de la septième et huitième tranches :
- `9c47ec33b33ea0d675a582c19cffed483deb856d` — directive de correction.
- `87f063e88ed5a87e057a084879b454aa70f9be3e` — test de correction.
- `162d3c85a4b743abc5d2f20eb99db792953045f6` — injection de correction dans le prompt Termux.
- `f7c24fd99d307d171a7feec54dd941cd39054aea` — import Android manquant.
- `a12ebce9397f4164c2e15c9f5e37be07f9cc4853` — directive ordonnée multi-tâches.
- `c9703dd7fea6b7e664d676045df615ce1001e88a` — test multi-tâches.
- `a10c1a012d5e926c998a99521f995433ca87b03e` — injection des directives de tâches, relances et profondeur.
- `a9cf52a5071204aa8bb9e5485d6f48d22709b731` — formatage lisible des séparateurs de sous-tâches.

Validation CI du commit `a9cf52a5071204aa8bb9e5485d6f48d22709b731` :
- Run `46851425511` : SUCCESS.
- Tous les tests JVM : SUCCESS.
- Assemblage APK debug : SUCCESS.
- Vérification de l'APK : SUCCESS.
- Téléversement des rapports et de l'APK : SUCCESS.
- Tests sur appareil Infinix : NOT TESTED.

Statut : intégration correction + multi-tâches PASS en CI ; APK assemblé et vérifié par CI ; test sur appareil NOT TESTED ; aucune fusion dans `main`.


## Neuvième tranche — exécution CORE indépendante des sous-tâches

- Ajout de `OrionMultiTaskOrchestrator`, appelé par `OrionCore.respond()` uniquement lorsque l'analyse identifie au moins deux sous-tâches explicites.
- Chaque sous-tâche reçoit maintenant un appel distinct à la passerelle de modèle, dans l'ordre détecté (maximum six).
- Le résultat d'une sous-tâche réussie est ajouté au contexte borné transmis à la suivante ; les sous-tâches dépendantes peuvent donc réutiliser les résultats précédents.
- Chaque résultat reste séparé dans la réponse finale. Une sous-tâche en échec est marquée « Non exécutée » ; les réponses réussies ne sont pas supprimées.
- Si aucune sous-tâche n'aboutit, le CORE renvoie un état d'indisponibilité ou d'erreur fournisseur au lieu de déclarer une réussite.
- Tests ajoutés : appels indépendants et ordonnés, transmission du résultat précédent, échec partiel et indisponibilité totale.
- Validation CI dédiée au code multi-tâches : run `46859814194`, SUCCESS, tests JVM + assemblage APK + vérification APK.

Limites : le CORE exécute des générations de modèle indépendantes, pas des actions externes autonomes. L'identification des dépendances reste séquentielle et fondée sur les séparateurs explicites ; aucun planificateur de graphe de tâches ni vérificateur factuel automatique n'est encore intégré. La revue de cohérence croisée des réponses reste à intégrer.

## Dixième tranche — corrections Portable DATA

- La limite de la catégorie `models` dans `PortableDataArea` est alignée sur le contrat de sauvegarde : 4 Gio par entrée, au lieu de 64 Mio. Les autres catégories conservent leurs quotas dédiés.
- `PortableDataPayload` continue de lire le fichier publié dans `data/` après le commit, au lieu de référencer le fichier temporaire qui vient d'être supprimé.
- La récupération des transactions prend désormais un instantané des sessions avant de supprimer les répertoires, évitant de modifier le `DirectoryStream` pendant son parcours.
- Tests ajoutés : lecture du payload avant et après commit, récupération de plusieurs transactions interrompues dans un même démarrage, et quota modèles de 4 Gio.

## Onzième tranche — préflight des sauvegardes

- L'export énumère les fichiers avec une limite de `MAX_ENTRIES + 1`, au lieu de matérialiser sans borne tout l'arbre DATA.
- Les entrées sont contrôlées avant la création des fichiers temporaires : liens symboliques, types de fichiers, chemins canoniques, limites par catégorie et taille totale.
- Un préflight d'espace libre est effectué avant export. Il estime l'espace nécessaire pour conserver simultanément l'archive ZIP et le fichier chiffré, avec une marge minimale.
- Le préflight d'espace pour l'import/restauration n'est pas encore traité ; il devra tenir compte de l'archive déchiffrée, des fichiers extraits et des sauvegardes de remplacement.
- Le parcours utilise les flux NIO compatibles Java 8, sans dépendre de `Stream.toList()` sur les appareils Android plus anciens.

## Validation et limites de cette reprise

- Le run `46860339584` (commit `fac73c7dcc039a20d4dd10e3784e87220e9b9ce9`) a révélé que `Files.writeString/readString` n'étaient pas exposées par la configuration Android des tests. Les tests ont été adaptés à `Files.write/readAllBytes`.
- Le run `46860883698` a ensuite révélé une séquence d'échappement littérale introduite dans le chaînage NIO de l'export. Le code a été corrigé dans `8a1570fafddb1c0e4e3aa4f37f542d92ece66189`.
- Validation finale du code : run `46861103226`, commit `8a1570fafddb1c0e4e3aa4f37f542d92ece66189`, conclusion SUCCESS.
- Étapes confirmées SUCCESS : tous les tests JVM, assemblage APK debug, vérification APK et téléversement des rapports/APK.
- Dernier commit de code : `8a1570fafddb1c0e4e3aa4f37f542d92ece66189`. Les modifications restent sur `integration/orion-all-capabilities-20261202` ; `main` est préservée et aucune fusion n'est effectuée.
- Tests sur Infinix X6725 : NOT TESTED.


## Douzième tranche — instructions partagées, revue de cohérence et contradictions textuelles

- Le contrat `OrionModelRequest` transporte maintenant une liste commune d'instructions calculées par le CORE : correction d'une réponse antérieure, continuité contextuelle, profondeur de raisonnement et prudence en présence de conflits.
- La passerelle Termux/Qwen consomme ces instructions communes au lieu de reconstruire elle-même les règles. Le routeur transmet le même contrat aux passerelles candidates ; toute nouvelle passerelle peut exploiter le même champ.
- Pour les demandes multiples, le CORE effectue maintenant une revue supplémentaire des résultats obtenus. Elle recherche les contradictions internes, omissions et dépendances non satisfaites. Le rapport reste distinct des réponses initiales et porte explicitement la mention « avis du modèle, non vérification factuelle ».
- Ajout de `OrionTextConflictDetector`, détecteur local conservateur qui repère certaines propositions lexicalement identiques dont la polarité s'oppose (négation française explicite et petit dictionnaire d'antonymes). Les éléments sont transmis au modèle et signalés dans la réponse finale avec leurs sources.
- Limite assumée : ce détecteur ne comprend pas les paraphrases générales, ne tranche pas entre deux sources et peut manquer des contradictions exprimées avec un vocabulaire différent. La revue multi-tâches est une auto-revue du modèle, pas une validation indépendante.

## Treizième tranche — préflight de restauration et correction de récupération des connaissances

- Avant l'extraction d'une sauvegarde authentifiée, le gestionnaire inspecte maintenant les métadonnées ZIP avec `ZipFile` : nombre d'entrées, chemins, doublons, tailles décompressées, quotas par catégorie, conflits de destination et liens symboliques.
- Le préflight estime l'espace nécessaire pour les fichiers décompressés et les fichiers existants à sauvegarder en cas de remplacement. Si l'espace est insuffisant, la restauration s'arrête avant l'extraction et avant la publication de données.
- Un fournisseur d'espace disque injectable permet de tester le scénario de stockage insuffisant de manière déterministe.
- Une régression découverte pendant les tests a été corrigée dans `OrionCore` : les connaissances locales validées étaient réévaluées avec le même ensemble de déduplication et donc toutes rejetées. Le CORE conserve désormais les résultats locaux et déduplique uniquement les ajouts en ligne par rapport à eux.

## Fichiers modifiés dans ces tranches

- `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionIntelligencePipeline.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionMultiTaskOrchestrator.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionTextConflictDetector.kt` (nouveau)
- `android-app/app/src/main/java/com/orion/assistant/core/OrionDataBackupManager.kt`
- `android-app/app/src/main/java/com/orion/assistant/TermuxQwenModelGateway.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionIntelligencePipelineTest.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionTextConflictDetectorTest.kt` (nouveau)
- `android-app/app/src/test/java/com/orion/assistant/core/OrionDataBackupManagerTest.kt`

## Commits de cette reprise

- `51e9e731e126cb1d003a26aa6c42871872c357a6` — politique commune d'instructions modèle.
- `e815d142091fdd3fd43c1487515c5372dce9fb6a` — contrat des instructions dans le CORE.
- `ac2ee17682882df38f725582974d12da96dc66da` — revue de cohérence multi-tâches.
- `ed1ed0b64ee3428083c559383fb7832db264fe4e` — consommation des instructions communes par Termux/Qwen.
- `a9bcf3965833b9bb8fa14bf7bbd6102bb26151bd` — rendu du rapport de cohérence.
- `ced0d8fcf43eb5d71526a6bbaee97fed3e8f6921` / `36fd38e3cc34763cf8fb5b855841ed43da3b9b47` / `5d2c9b14377a009f2b5bed6d7ed27e09e03a1a07` — préflight de restauration et corrections associées.
- `ca9cff20b67691991685a4b4919315d31fe3340d` / `a7fff95bcaf4a637ee285bdba363c4ebf92347b0` / `61acfcb2e48007c897782a166f087c33ae0151c0` / `11a82a24bf026fc9444737a0f6aec012ea3f0cb4` — détecteur de contradictions textuelles et raccordement au CORE.
- `bcda0a71f04ecebf71e681ebdaacb1ac204a58c7` — correction de la déduplication des connaissances locales.
- `e5759cea2ea59ee3ca8bb2c58b1b99d030cc468b` / `2faef1b5a6aaebce91f9530052bf199a596ea6db` — ajustements des tests de régression.

## Validation CI de la douzième et treizième tranches

- Run `46865616267`, HEAD `2faef1b5a6aaebce91f9530052bf199a596ea6db` : SUCCESS.
- Tests JVM : SUCCESS.
- Assemblage APK debug : SUCCESS.
- Vérification APK : SUCCESS.
- Téléversement des rapports et de l'APK : SUCCESS.
- Les runs précédents ayant échoué pendant cette reprise ont servi à corriger des assertions de tests et une déduplication fautive ; le HEAD courant est validé par le run final ci-dessus.
- Tests sur Infinix X6725 : NOT TESTED.

- Branche de travail : `integration/orion-all-capabilities-20261202`.
- Branche `main` : `479a266ffb9b9db2268d3fb345938f6ca615bddd`, préservée.
- Écart après cette reprise : 133 commits en avance, 0 en retard ; aucune fusion.


## Quatorzième tranche — compréhension contextuelle et formulations françaises élargies

- Extension des formulations d'information reconnues : « que sais-tu de… », « peux-tu me dire… », « quelles sont… », « à quoi sert… ».
- Extension des marqueurs de comparaison, planification, action, explication et analyse avec des synonymes et formulations conversationnelles courantes.
- La résolution des relances détecte maintenant les pronoms isolés avec des frontières de mots : « Explique ça plus simplement » peut retrouver le dernier sujet utilisateur au lieu de perdre le référent à cause d'un espace final absent.
- La décomposition des demandes reconnaît aussi des connecteurs d'ordre tels que « d'abord », « premièrement », « deuxièmement », « enfin » et « finalement ».
- Le CORE transmet au modèle que la classification locale est indicative : le modèle doit interpréter sémantiquement le message complet et ne pas forcer sa réponse dans une catégorie lexicale imprécise.
- L'orchestrateur conserve les instructions de la demande initiale (notamment une correction) lorsqu'il crée les requêtes individuelles de chaque sous-tâche.

Tests ajoutés : formulations naturelles d'information, résolution de « ça » dans le contexte et segmentation avec connecteurs ordinaux.

Commit de cette tranche :
- `ad9191988fd9b99c1f6167981716b2cac93e5eca` — extension du pipeline de compréhension.
- `eb6cfcf60748d91fece56393b81d781774bdfc27` — consigne de fallback sémantique et synonymes d'analyse.
- `8540c3a59f7aa40a68222a65a89c8e40d790a164` — conservation des instructions initiales dans l'orchestrateur.
- `e08d90cce999d247a56060ecca73b778ef705d41` — tests de formulations naturelles et connecteurs.

Validation CI du HEAD `e08d90cce999d247a56060ecca73b778ef705d41` :
- Run `46866687029` : SUCCESS.
- Tests JVM : SUCCESS.
- Assemblage APK debug : SUCCESS.
- Vérification APK : SUCCESS.
- Téléversement des rapports et APK : SUCCESS.

Limites : la compréhension reste hybride. Les règles locales fournissent des indices structurés, tandis que l'interprétation sémantique complète dépend toujours du modèle effectivement connecté. Les formulations inconnues ne sont pas encore classées par un classificateur linguistique indépendant du modèle.


## Quinzième tranche — raisonnement approfondi et limites de vérification factuelle

- Les consignes partagées du CORE demandent maintenant de séparer les faits présents dans les sources, les déductions et les hypothèses.
- Le modèle doit citer uniquement les sources effectivement transmises, ne pas fabriquer d'URL ou d'extrait et signaler ce qui manque.
- Le CORE interdit explicitement de transformer le simple nombre de références en verdict de vérité. Le vérificateur existant ne produit un verdict que lorsqu'il reçoit des affirmations traçables, des extraits et des sources indépendantes.
- Cette tranche renforce la discipline de raisonnement ; elle ne prétend pas ajouter un extracteur automatique de claims ni une vérification factuelle universelle. Ces deux éléments restent à développer.

Commit :
- `da821789866495ade0f17ca79d02408b5e171449` — politique de preuve et raisonnement sourcé.
- `9d8d2651d6e4c638a827e08b50bada05aee762a5` — test de la politique de preuve.

Validation CI du HEAD `9d8d2651d6e4c638a827e08b50bada05aee762a5` :
- Run `46867830694` : SUCCESS.
- Tests JVM : SUCCESS.
- Assemblage APK debug : SUCCESS.
- Vérification APK : SUCCESS.
- Téléversement des rapports et APK : SUCCESS.

Limite persistante : l'extraction et la vérification automatique d'affirmations individuelles à partir des réponses et des documents ne sont pas encore implémentées. Le verdict factuel reste disponible uniquement via le port explicite `assessEvidence(claims)` alimenté par un extracteur traçable.
