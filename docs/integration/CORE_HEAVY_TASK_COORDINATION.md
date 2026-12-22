# CORE — coordination des opérations lourdes

Le CORE Android enveloppe maintenant les générations de modèle dans un coordinateur partagé : une seule opération lourde active et au plus une opération en attente. Le surplus est rejeté, les appels imbriqués du même thread sont réentrants et les attentes interrompues sont retirées.

Les adaptateurs non liés au modèle utilisent `OrionCore.executeHeavyTask(name) { ... }` ou une instance de `OrionHeavyTaskCoordinator` ; le verrou compagnon est partagé dans le processus Android. Les chemins documentaires, sauvegardes/restaurations et synchronisation listés ci-dessous sont raccordés. Les workers de veille/audit et tout traitement exécuté dans un autre processus restent à examiner.


## Raccordement des opérations Android
- L'extraction DOCX/XLSX/PPTX, PDF et images dans l'import de documents Android passe maintenant par `OrionCore.executeHeavyTask("document.extract")`.
- Les générations du modèle restent enveloppées par le même coordinateur de cette instance CORE.
- La lecture du fichier et la persistance DATA restent hors de la section critique ; seule l'extraction/parsing potentiellement coûteuse est admise par le coordinateur.
- Le worker WorkManager des snapshots automatiques appelle lui aussi le coordinateur partagé. Les workers de veille/audit ne sont pas déclarés couverts ; les processus Android séparés et les autres appareils ne partagent pas ce verrou.


## Portée process-wide — mise à jour
Le verrou et ses métriques résident maintenant dans le compagnon de `OrionHeavyTaskCoordinator` : toutes les instances créées dans le même processus Android partagent la même file et la même limite d'admission. Cela inclut :
- génération de modèle via le CORE Android ;
- extraction et parsing des documents ;
- sauvegarde/restauration manuelle DATA ;
- snapshots automatiques WorkManager ;
- préparation et livraison des lots de synchronisation fédérée.

La limite reste une tâche active et une seule en attente ; le surplus est refusé. La portée est le processus Android courant, pas un verrou distribué entre plusieurs processus ou appareils. Le résultat `BUSY` de la livraison de synchronisation signale un refus d'admission, pas une livraison ni une nouvelle tentative déjà planifiée.


Le worker de snapshot automatique retourne maintenant `Result.retry()` lorsque l'admission du coordinateur est saturée ou interrompue ; un refus de file n'est donc pas comptabilisé comme une défaillance d'E/S du snapshot.
