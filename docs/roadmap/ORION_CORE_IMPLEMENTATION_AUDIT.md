# ORION — Audit d’implémentation des CORE

Date de l’audit : 24 décembre 2026  
Branche auditée : `orion-ultimate-remix1`

## Portée et niveau de preuve

Audit statique des sources TypeScript, Kotlin et Python, ainsi que des tests présents dans le dépôt. Aucun test, build Android, build web ou test Termux n’a été exécuté dans le cadre de cet audit. Aucune GitHub Action n’a été déclenchée.

Les termes « présent dans le code », « raccordé », « exécutable » et « vérifié » désignent des états différents. Cet audit ne transforme pas la présence d’un gestionnaire en preuve de fonctionnement sur appareil.

## 1. CORE TypeScript — architecture des 32 domaines

Sources principales :

- `src/core/OrionCore.ts`
- `src/core/OrionMainDomainCatalog.ts`
- `src/core/OrionMainDomainExecutors.ts`
- `src/core/OrionMainDomainRegistry.ts`
- `src/core/OrionArchitectureRuntime.ts`

Constats :

1. Le catalogue décrit 32 domaines et 105 capacités déclarées.
2. Le module des exécuteurs crée 32 emplacements d’exécution à partir du catalogue.
3. Le constructeur de `OrionCore` assemble des gestionnaires issus des modules spécialisés, puis accepte des gestionnaires additionnels fournis par l’appelant.
4. `executeMainDomainCapability` transmet l’exécution à l’exécuteur du domaine, au gestionnaire de capacité et à l’autoriseur CORE. L’exécuteur refuse notamment une capacité non déclarée, un gestionnaire absent ou une absence d’autoriseur.
5. Plusieurs adaptateurs restent optionnels : visuel, documents, système, réseau, matériel, mobilité, domicile et résilience. Leur absence doit rester visible et les opérations protégées doivent échouer de manière sûre.
6. Les définitions du catalogue portent encore le statut `SPECIFICATION_ONLY`; les contrats runtime portent `ROUTE_PREPARED`. Cela n’équivaut ni à une validation fonctionnelle ni à une validation sur Android.
7. Le registre `OrionMainDomainRegistry` est distinct du catalogue runtime : il sert à conserver des fiches historiques documentées avec références de source. Il ne doit pas être rempli artificiellement à partir du catalogue de conception.

Corrections effectuées pendant cet audit :

- Le validateur du registre associe désormais un numéro de domaine au slot historique `main-domain-slot-NN`, et contrôle la cohérence entre le numéro et l’identifiant.
- La vue d’architecture expose à nouveau `mainDomainDefinitions`, `mainDomainSlots32`, `mainDomainDefinitionStatus` et `missingMainDomains`, tout en conservant les champs historiques déjà exposés.
- Le test d’architecture a été aligné sur le contrat runtime actuel : `ROUTE_PREPARED` et identifiant d’exécuteur explicite.
- Une nouvelle suite `src/test/OrionMainDomainExecution.test.ts` vérifie la couverture de toutes les capacités déclarées, une exécution via le moteur linguistique, le refus d’autorisation et le rejet d’un domaine inconnu.

**État de validation :** les corrections et tests sont enregistrés dans GitHub, mais ils n’ont pas encore été exécutés. La couverture effective des 105 capacités doit être confirmée par cette suite dans un environnement local de test autorisé.

## 2. CORE Android/Kotlin — moteur natif distinct

Source principale : `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt`.

Le CORE Kotlin expose un registre de capacités, un Master Agent, des dépôts mémoire/connaissances, une politique de recherche en ligne et un coordinateur des tâches lourdes. Il enregistre notamment les capacités d’automatisation, de skills, de veille et de pédagogie lorsque leurs dépendances sont présentes.

Dans le fichier audité, il n’existe pas de raccordement direct aux identifiants `main-domain-01` à `main-domain-32`. Il s’agit donc d’une architecture CORE native distincte, et non d’un portage démontré du routeur des 32 domaines TypeScript.

Des tests Kotlin couvrent déjà l’orchestration conversationnelle, la récupération mémoire/connaissances, Thoth et les missions. Ils ne constituent pas une preuve de parité avec les 32 domaines TypeScript.

## 3. CORE Termux/Python — registre de routes opérationnelles

Sources principales :

- `termux-runtime/orion_core.py`
- `termux-runtime/orion_termux_runtime.py`

Le CORE Python maintient une table de routes enregistrées, refuse les routes inconnues et distribue les appels par `dispatch` ou `dispatch_request`. Pendant cet audit, ses deux coordinateurs indépendants ont été remplacés par une instance partagée : génération du modèle, routes légères/lourdes et missions spécialistes passent désormais par la même admission. Les routes légères reçoivent la priorité 0, les demandes de continuation la priorité 1 et les opérations lourdes/modèle la priorité 2. La réentrance du thread propriétaire permet aux opérations internes d’appeler le modèle sans ouvrir une seconde voie parallèle.

Des tests ont été ajoutés pour vérifier que les missions spécialistes réservent la file commune et qu’une route légère attend la fin d’une génération déjà active. Ces tests n’ont pas encore été exécutés ; la conformité effective à la limite d’une tâche active et d’une seule en attente reste donc à confirmer localement.

Le runtime Termux est le noyau de routage opérationnel Python actuel, mais ses identifiants de routes ne constituent pas automatiquement les 32 domaines TypeScript. Une couche d’interopérabilité explicite sera nécessaire avant de prétendre à une architecture unifiée.

Le fichier `termux-runtime/orion_runtime.py` est un autre bootstrap local plus ancien, avec ses propres constantes de ports et son propre stockage SQLite. Il doit rester distingué de la façade intégrée `orion_termux_runtime.py` jusqu’à décision explicite de consolidation.

## 4. Décision d’architecture proposée

- Conserver CORE Kotlin comme autorité native de l’APK et CORE Python comme autorité du runtime Termux, sans remplacer les implémentations existantes.
- Garder le catalogue TypeScript comme contrat de domaines et surface d’orchestration, mais ne pas le déclarer maître d’exécution sur Android avant raccordement vérifié.
- Définir ensuite un contrat d’échange versionné entre les CORE : identifiant de tâche, domaine/capacité, schéma d’entrée/sortie, permissions, consentements, état, provenance, annulation et résultat.
- Faire passer toute action protégée par l’autorité CORE de la plateforme qui l’exécute.
- Conserver les tests et les adaptateurs existants ; ajouter des tests de contrat et de compatibilité avant toute migration.

## 5. Étapes de validation restantes

1. Exécuter les tests TypeScript locaux : `npm test` et `npm run lint`.
2. Corriger toute régression révélée avant de poursuivre.
3. Ajouter des tests de contrat pour les adaptateurs optionnels et les refus de permission.
4. Cartographier les capacités Kotlin réellement enregistrées par rapport aux 32 domaines, sans les assimiler par simple nom.
5. Cartographier les routes Python réellement enregistrées et les relier au contrat versionné.
6. Valider séparément sur Termux et sur Android.
7. Ne lancer aucune GitHub Action avant la compilation finale de l’APK.

## Conclusion

ORION possède déjà trois CORE complémentaires mais non encore harmonisés : un CORE Kotlin natif, un CORE Python de routes Termux et un CORE TypeScript qui expose le catalogue et l’exécution des 32 domaines. La prochaine étape n’est pas de remplacer l’un par l’autre : c’est de stabiliser leurs contrats, mesurer leur couverture par des tests réels et établir une interopérabilité contrôlée.
