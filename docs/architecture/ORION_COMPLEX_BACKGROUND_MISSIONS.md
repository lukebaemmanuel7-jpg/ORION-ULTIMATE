# ORION — missions complexes en arrière-plan

## Cycle de vie parent/enfants

Une mission complexe confiée à un responsable ne doit plus être déclarée terminée dès que ses sous-tâches sont créées.

Le CORE applique désormais le cycle suivant :

1. Le responsable reçoit une mission et demande une délégation structurée.
2. Le dispatcher ne peut affecter que des collaborateurs directs, dans la limite de trois enfants par niveau.
3. Le lot d'enfants est persisté atomiquement dans le journal chiffré.
4. Le parent passe à l'état `WAITING_CHILDREN`; il reste ouvert pendant l'exécution des sous-tâches.
5. WorkManager réveille séquentiellement le Worker jusqu'à épuisement de la file.
6. Le store réconcilie les parents dans la même transaction durable que la fin ou l'échec du dernier enfant (et lors de la récupération de file) :
   - tous les enfants terminés : parent `COMPLETED`, avec agrégation bornée des livrables, sans attendre un réveil Worker supplémentaire;
   - au moins un enfant en échec ou bloqué : parent `FAILED` avec code générique `child_task_failed`;
   - enfants encore actifs : parent conservé en `WAITING_CHILDREN`.
7. Tout livrable terminé par un agent non-QA déclenche une tâche QA indépendante, y compris une réponse directe d'un responsable de département qui n'a pas eu besoin de déléguer. Les missions parentes terminées après attente des enfants déclenchent également leur propre revue QA.

## Persistance et reprise

- Le nouvel état est stocké dans le même journal chiffré AES-GCM; le format binaire n'ajoute aucun champ.
- L'ancien format de tâches reste lisible : le champ statut est déjà sérialisé comme chaîne.
- Le verrouillage inter-processus du store reste responsable de la transition atomique.
- Les enfants sont persistés avant que le parent passe en attente.
- Si un Worker retrouve une tâche `RUNNING` encore dans son délai de bail de dix minutes, il ajoute un réveil différé à onze minutes. Cela évite d'épuiser les reprises immédiates avant que le store puisse récupérer une tâche interrompue.
- Une interruption ne doit pas faire passer prématurément le parent à COMPLETED.

## Limites actuelles

- Le Worker Android reste séquentiel et soumis aux fenêtres d'exécution et contraintes d'Android/WorkManager; le réveil différé ne garantit pas une exécution à l'heure exacte.
- Il n'existe pas encore de parallélisme multi-processus, d'ordonnanceur cloud permanent ni de reprise utilisateur interactive.
- L'agrégation actuelle est un résumé borné des sorties; une étape de synthèse dédiée par le responsable reste à ajouter. La revue QA de niveau mission est maintenant planifiée après la transition du parent vers `COMPLETED`.
- Les agents n'ont pas d'accès autonome à GitHub, au shell, aux déploiements ou aux actions sensibles.
- Aucun build, test local/CI ou essai sur appareil n'est revendiqué dans cette tranche.

## Preuves requises avant activation générale

- Tests CORE sur parent/enfants imbriqués : succès complet, échec partiel, blocage et redémarrage.
- Vérification de migration/lecture du journal chiffré avec le nouvel état.
- Test Android réel : application en arrière-plan, écran éteint, arrêt du processus et redémarrage.
- Mesures RAM, batterie, durée et stockage sur l'Infinix cible.


## Supervision Android des tâches agent

Le panneau de supervision de l'écran Mémoire lit directement le snapshot du journal chiffré `EncryptedFileOrionAgentTaskStore`, qui reste la source de vérité de l'exécution. Il affiche les compteurs par état, les 40 tâches les plus récentes, l'équipe et l'agent, les tentatives, les erreurs et un extrait des livrables. L'interface ne déduit jamais qu'une tâche a été exécutée à partir de la seule présence d'un travail WorkManager.

Le bouton d'actualisation relit le journal durable. Le bouton de relance ne fait qu'ajouter un réveil WorkManager lorsque des tâches sont en attente; il ne contourne ni l'autorisation CORE, ni les contraintes Android, ni les transitions du journal. Les missions historiques de `OrionMissionJournal` restent séparées: aucune copie parallèle des états agent n'est créée dans ce journal, afin d'éviter deux sources de vérité.


## Mémoire opérationnelle des agents

Les sorties de tâches COMPLETED sont projetées de façon déterministe dans le domaine chiffré TASK du dépôt mémoire universel déjà partagé avec le CORE. La projection est limitée aux livrables non vides de 10 000 caractères maximum; elle conserve le titre, le résultat, l'équipe, l'agent et les horodatages, mais jamais le prompt ni les codes d'erreur. Les tâches en attente, en cours, échouées ou bloquées ne sont pas mémorisées comme livrables.

Cette mémoire est un index de recherche secondaire et idempotent : le journal chiffré des tâches reste l'autorité pour les états, les tentatives et la reprise. Les résultats de missions parentes agrégées sont également projetés lorsqu'elles passent à COMPLETED. Le fournisseur des agents ne reçoit que des résultats recherchés dans MemoryDomain.TASK (trois au maximum); les domaines personnels, conversationnels et système restent exclus de cette injection.

La projection est couverte par des tests CORE portant sur l'isolation du domaine, le déterminisme, le rejet des tâches non terminées et les limites de taille. Ces tests sont ajoutés mais doivent encore être exécutés dans un environnement de build.


## Soumission guidée des missions complexes

Le CORE expose `submitMission` : une mission doit cibler une équipe déclarée et son responsable de département exact. Le groupe QA indépendant ne peut pas être choisi comme équipe de réalisation. L'objectif est borné à 12 000 caractères et enregistré comme tâche racine via le protocole de délégation existant; aucune génération de plan n'est exécutée au moment de la soumission. Le plan est produit par le responsable uniquement lorsque le Worker réclame la tâche et après contrôle d'autorisation.

L'écran de supervision Android permet de choisir une équipe et de saisir l'objectif. Après persistance de la mission racine, l'application demande un réveil WorkManager. Ce réveil reste soumis aux contraintes Android et ne garantit pas une exécution immédiate ou permanente. QA-01 est ajouté automatiquement par le Worker pour contrôler les livrables des spécialistes et des missions parentes.

Tests CORE ajoutés pour les soumissions valides, les équipes inconnues, QA indépendant, les responsables non conformes, les équipes incompatibles et les objectifs trop longs. Exécution et compilation encore requises.


## Couverture de la revue QA indépendante

Le Worker déclenche désormais QA-01 pour chaque livrable COMPLETED produit par un agent hors de l'équipe QA, quel que soit son niveau hiérarchique. Cela couvre les responsables de département lorsqu'ils répondent directement sans créer de sous-tâches, ainsi que les spécialistes. Les parents qui passent de WAITING_CHILDREN à COMPLETED sont traités séparément après la réconciliation du store. Les tâches QA ne déclenchent pas une nouvelle revue QA, ce qui évite une boucle infinie.

Cette modification étend la couverture fonctionnelle; elle n'établit pas que QA-01 s'est déjà exécuté sur un appareil. Compilation et validation runtime restent à effectuer.


## Contrat de verdict QA-01 (V1)

Chaque revue indépendante est maintenant une tâche directe de `qa.core`, sans passer par le protocole de délégation. Le responsable QA doit produire le marqueur `ORION_QA_VERDICT_V1`, suivi d'un objet JSON strict :
`{"verdict":"PASS|NEEDS_WORK|BLOCKED","findings":[]}`.

Le parseur CORE refuse les sorties en langage naturel sans marqueur, les verdicts inconnus, les schémas supplémentaires, les listes trop longues et les constats non bornés. PASS exige une liste vide; NEEDS_WORK et BLOCKED exigent au moins un constat. Le Worker expose le verdict parsé dans `orion_worker_status` (`pass`, `needs_work`, `blocked` ou `qa_invalid_verdict`). Le livrable et le verdict brut restent conservés dans le journal chiffré des tâches.

Limite actuelle : ce premier contrat rend la décision QA lisible et vérifiable par machine, mais ne transforme pas encore NEEDS_WORK en nouvelle mission corrective ni BLOCKED en suspension de la mission d'origine. Ces transitions de cycle de vie constituent la prochaine intégration; aucune validation d'exécution n'est revendiquée.


### Traitement borné de NEEDS_WORK

Lorsqu'une revue QA-01 valide retourne `NEEDS_WORK`, le runtime peut créer une unique tâche corrective déterministe (`fix-<UUID>`) pour l'agent d'origine. Cette tâche est liée au livrable source dans le journal chiffré et contient les constats QA ainsi que le contexte nécessaire, dans des limites de taille.

La politique CORE refuse la correction si la tâche source n'est pas terminée, si elle appartient à QA-01, ou si elle est déjà une tâche corrective. L'identifiant déterministe rend la création idempotente : une relance du Worker ne crée pas de doublon. La tâche corrective reçoit ensuite sa propre revue indépendante QA-01. Si cette seconde revue retourne encore NEEDS_WORK, le cycle s'arrête avec le statut `needs_work_limit_reached`; aucune boucle de correction n'est lancée.

`BLOCKED` et les verdicts mal formés sont remontés séparément (`blocked` et `qa_invalid_verdict`) sans modifier automatiquement l'état du livrable d'origine. Une future évolution devra ajouter une transition de suspension explicite et auditée avant de pouvoir considérer BLOCKED comme un changement d'état métier.


La supervision Android relie désormais chaque verdict QA parsé à la tâche livrée correspondante et affiche le verdict ainsi que ses constats dans la fiche de cette mission. Le journal chiffré des tâches reste la source de vérité; l'interface ne crée pas de copie d'état.


## Suspension et reprise contrôlées après QA-01 BLOCKED

Le verdict QA-01 `BLOCKED` ne se limite plus à un état de compte rendu. Le Worker demande au journal chiffré de faire passer le livrable source de `COMPLETED` à `SUSPENDED`, en conservant son résultat et en enregistrant le motif `qa_review_blocked`. La transition est atomique et refusée si la tâche source n'est plus terminée.

Une mission parente qui attendait cet enfant est réconciliée comme échouée avec `child_task_failed`; les états terminaux des enfants ne sont donc pas masqués.

La supervision Android distingue les missions suspendues et propose une reprise explicite. L'utilisateur doit fournir des instructions révisées et confirmer l'action. Le store remet alors la tâche en file, inclut le motif QA et un extrait borné à 4 000 caractères de l'ancien livrable dans le contexte, et refuse toute instruction qui dépasserait la limite de taille plutôt que de la tronquer. Le compteur de tentatives est réinitialisé pour cette reprise explicitement approuvée. Les ancêtres échoués uniquement à cause de `child_task_failed` sont rouverts en `WAITING_CHILDREN` dans la même transaction; la réconciliation les referme immédiatement si un autre enfant reste en échec.

Les reprises ne sont donc ni automatiques ni silencieuses. Les tests couvrent la suspension avec conservation du livrable, la reprise explicite, le refus d'une seconde reprise et la réactivation d'une mission parente. Ces tests sont ajoutés mais n'ont pas été exécutés.


## Nouvelle tentative contrôlée des tâches FAILED

Les tâches terminales `FAILED` peuvent désormais faire l'objet d'une nouvelle tentative explicite, avec instructions révisées et confirmation depuis la supervision Android. La tâche doit être une feuille sans enfant; un parent échoué par `child_task_failed` ne peut pas être relancé directement. Les tâches `BLOCKED` restent non relançables par cette voie : l'autorisation ou la condition bloquante doit d'abord être résolue.

Le store chiffre et conserve le contexte précédent (code d'erreur et extrait borné des instructions), ajoute les nouvelles instructions sans les tronquer, remet la tâche en file et réinitialise le compteur de tentatives. Les ancêtres en échec causé par un enfant sont réactivés en `WAITING_CHILDREN` dans la même transaction; les autres enfants sont réévalués par la réconciliation.

Cette reprise ne contourne ni l'autorisation de l'agent, ni les contraintes WorkManager, ni le traitement QA indépendant. Les tests couvrent les tâches feuilles, les refus de retry pour BLOCKED et parents avec enfants, ainsi que la réactivation des parents. Ils sont ajoutés mais non exécutés.


## Réévaluation contrôlée des tâches BLOCKED

Un parcours distinct permet de réévaluer certains blocages liés à l'autorisation ou à la disponibilité du fournisseur (`authorization_denied`, `delegation_unavailable`). Il exige des instructions révisées et une confirmation dans la supervision Android. Le store refuse les autres codes de blocage, les tâches ayant des enfants et les instructions trop longues.

La remise en file ne vaut jamais autorisation. Le Worker reprend le chemin normal et le CORE réexécute le contrôle d'autorisation avant l'appel du fournisseur. Si la condition n'a pas été corrigée, la tâche est bloquée à nouveau. Les erreurs internes telles que `invalid_claim_state` ne sont pas réessayables par cette interface.

Les tests couvrent les codes autorisés, les erreurs internes, les dépendances enfant et l'exigence d'instructions. Ils sont ajoutés mais non exécutés.


## Archivage chiffré des arbres de missions terminés

Le journal actif conserve une limite stricte de 256 tâches. Pour éviter toute suppression automatique ou le blocage permanent de la file après saturation, le store expose un archivage explicite vers un second `EncryptedFileOrionAgentTaskStore`, placé dans le sous-dossier `archive/` et chiffré avec la même clé Keystore. L'archive est plafonnée à 512 tâches et 32 Mio; à capacité atteinte, elle refuse les nouvelles archives sans écraser les anciennes.

- Seuls les arbres complets dont toutes les tâches sont terminales (`COMPLETED`, `FAILED`, `BLOCKED` ou `SUSPENDED`) et antérieures à la date de coupure sont éligibles.
- Les arbres parent/enfants et les tâches QA liées sont déplacés ensemble; une mission encore active ou incomplète reste dans le journal opérationnel.
- L'archive conserve les tâches, les liens parentaux et les 32 dernières transitions de chaque tâche.
- Le déplacement suit une stratégie copie-d'abord puis retrait du journal actif. En cas d'interruption entre les deux écritures, une copie peut rester dans les deux journaux, mais aucune donnée n'est perdue; la reprise reconnaît la copie identique.
- Le panneau Android permet d'archiver explicitement les missions terminées depuis au moins 30 jours, par lots de 20, et de consulter les archives.
- L'export JSON d'audit inclut désormais les tâches actives et jusqu'à 512 tâches archivées, sans prompts, livrables, titres/objectifs ni secrets.

L'archivage ne s'exécute jamais automatiquement et n'efface aucune mission. Les tests de migration, d'interruption, de capacité et de non-duplication doivent encore être exécutés avec la suite CORE avant de déclarer cette capacité validée.
