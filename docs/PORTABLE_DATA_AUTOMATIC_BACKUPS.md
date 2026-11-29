# ORION — planification des sauvegardes automatiques (point 3)

## État de cette livraison

Cette livraison ajoute la politique de planification déterministe au CORE Kotlin/JVM. Elle ne déclenche pas encore de tâche Android et ne prétend pas qu'une sauvegarde a été exécutée. L'adaptateur WorkManager, la persistance durable de la configuration, le pipeline de capture/signature, la rétention et les tests d'intégration restent à intégrer.

## Contrat de planification

- Fréquences : intervalle (15 minutes à un an), quotidienne ou hebdomadaire.
- Calendrier quotidien/hebdomadaire : heure locale et zone IANA explicites; les changements d'heure suivent les règles java.time.
- Contraintes configurables : Wi-Fi obligatoire, chargeur, niveau minimal de batterie, pause en faible mémoire et seuil thermique.
- Une capacité inconnue bloque l'exécution lorsqu'elle est nécessaire à une décision sûre.
- Les tentatives échouées utilisent un backoff exponentiel borné à 24 heures.
- Les états invalides et les quotas hors limites sont refusés.
- La politique est pure : aucune lecture, copie, suppression ou modification de data/.

## Connexion au moteur de sauvegarde

L'adaptateur de plateforme devra :
1. traduire la configuration validée en contraintes WorkManager;
2. réveiller le CORE après redémarrage, sans service permanent;
3. recalculer les contraintes et appeler PortableDataBackupSchedulePlanner.decide juste avant l'exécution;
4. construire un index courant audité, puis utiliser PortableDataIncrementalBackupPlanner;
5. créer un snapshot immuable avec PortableDataSnapshotStore;
6. signer le manifeste via le fournisseur de clés protégé; sans confiance cryptographique valide, conserver le snapshot et signaler le blocage, sans lancer de GC;
7. enregistrer l'état du run de façon atomique, puis appliquer une rétention qui respecte les pins;
8. utiliser des retries idempotents et des notifications non intrusives.

## Contraintes appareil

Sur un téléphone Android à ressources limitées, le worker doit utiliser un dispatcher IO, limiter les buffers, vérifier l'espace libre avant capture, interrompre proprement en cas de pression mémoire ou thermique et ne jamais charger de modèle GGUF. Une seule capture doit être active par racine data/.

## Validation

Les tests JUnit ajoutés couvrent fréquence, succès, désactivation, contraintes réseau/batterie/charge/thermique/mémoire, backoff, champs invalides et calendrier local. Ils ne sont pas déclarés PASS tant qu'un runner Kotlin/JVM n'a pas effectivement exécuté la suite.
