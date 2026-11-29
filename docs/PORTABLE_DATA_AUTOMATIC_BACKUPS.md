# ORION — planification des sauvegardes automatiques (point 3)

## État de cette livraison

Le CORE Kotlin/JVM possède maintenant une politique déterministe et l'application Android possède un premier adaptateur WorkManager. La programmation reste désactivée par défaut : aucun snapshot automatique ne démarre tant que l'application n'a pas explicitement appelé configure() avec une configuration validée.

Le worker capture actuellement un snapshot local via PortableDataSnapshotStore. Cette première intégration n'est pas encore le pipeline final de sauvegarde universelle.

## Fonctions développées

- Fréquences CORE : intervalle (15 minutes à un an), quotidienne ou hebdomadaire.
- Calendrier quotidien/hebdomadaire : heure locale et zone IANA explicites; les changements d'heure suivent les règles java.time.
- Contraintes configurables : Wi-Fi, chargeur, niveau minimal de batterie, faible mémoire et seuil thermique.
- Une capacité inconnue bloque l'exécution lorsqu'elle est nécessaire à une décision sûre.
- Tentatives échouées : backoff exponentiel borné à 24 heures.
- État de run conservé dans SharedPreferences avec commit synchrone.
- WorkManager : travail unique, différé, persistant à travers les redémarrages gérés par WorkManager, sans service permanent.
- Le worker revalide la politique et les contraintes juste avant la capture.
- La capture s'exécute hors du thread UI et réutilise les contrôles d'intégrité de PortableDataSnapshotStore.
- La programmation est désactivée par défaut et peut être désactivée explicitement.
- Une planification en chaîne utilise APPEND_OR_REPLACE pour éviter qu'un worker ne s'annule lui-même lorsqu'il programme l'exécution suivante.
- Le moteur GGUF n'est jamais chargé pour sauvegarder les données.

## Limites connues — non présentées comme terminées

- Aucun écran de configuration utilisateur n'est encore raccordé à configure()/disable().
- Le worker capture un snapshot complet; le planificateur incrémental existant n'est pas encore relié au pipeline de copie.
- Le manifeste n'est pas encore signé par un fournisseur de clés Android protégé.
- Le GC et la rétention ne sont pas déclenchés par ce worker; aucune suppression automatique n'est effectuée.
- Le snapshot n'est pas encore exporté vers un emplacement externe/SAF ni synchronisé vers un autre appareil.
- La persistance du planning repose actuellement sur SharedPreferences; migration vers le stockage portable chiffré et versionné à définir.
- Les garanties exactly-once après une extinction brutale entre la publication du snapshot et l'écriture de l'état ne sont pas encore démontrées. Le worker doit être testé en reprise après crash.
- La planification Android exacte pour les heures quotidiennes/hebdomadaires dépend de réveils WorkManager différés; Android peut retarder une tâche selon Doze, économie d'énergie et restrictions constructeur.

## Pipeline final attendu

1. Traduire la configuration validée en contraintes WorkManager.
2. Recalculer les contraintes et appeler PortableDataBackupSchedulePlanner.decide juste avant l'exécution.
3. Construire un index courant audité, puis utiliser PortableDataIncrementalBackupPlanner.
4. Préparer et publier un snapshot immuable avec PortableDataSnapshotStore.
5. Signer le manifeste via le fournisseur de clés protégé; sans confiance cryptographique valide, conserver le snapshot et signaler le blocage, sans lancer de GC.
6. Enregistrer l'état du run de façon atomique et idempotente.
7. Appliquer une rétention qui respecte les pins, uniquement après validation et confirmation des politiques de confiance.
8. Ajouter export, SAF, notification de résultat et interface de configuration.

## Contraintes appareil

Sur un téléphone Android à ressources limitées, le worker doit utiliser des buffers bornés, vérifier l'espace libre avant capture, interrompre proprement en cas de pression mémoire ou thermique et ne jamais charger de modèle GGUF. Une seule capture doit être active par racine data/.

## Validation

Les tests JUnit du planificateur couvrent fréquence, succès, désactivation, contraintes réseau/batterie/charge/thermique/mémoire, backoff, champs invalides et calendrier local. Ils ne sont pas déclarés PASS tant qu'un runner Kotlin/JVM n'a pas effectivement exécuté la suite. Les tests Android WorkManager et les tests sur Infinix restent NOT RUN / NOT TESTED.
