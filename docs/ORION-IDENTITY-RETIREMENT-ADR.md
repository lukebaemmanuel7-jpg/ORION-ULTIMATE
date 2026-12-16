# ADR — Procédure sûre de retrait de l'identité fédérée ORION

Date : 16 décembre 2026  
Statut : **coordinateur, backend concret, gate durable et inventaire des magasins intégrés dans la branche; compilation et validation instrumentée encore en attente**.

## 1. Périmètre

Cette procédure concerne uniquement l'identité cryptographique fédérée de cet appareil. Elle ne doit pas effacer implicitement :
- l'historique des conversations;
- la mémoire personnelle chiffrée;
- la base de connaissances;
- les tâches, missions ou documents locaux.

La suppression de ces données constitue une opération distincte, avec son propre inventaire et consentement. Révoquer un pair n'est pas supprimer l'identité locale.

## 2. Inventaire confirmé dans le code

L'identité fédérée Android repose notamment sur :
- un identifiant d'appareil non secret stocké dans `noBackupFilesDir` via `AtomicFile`, avec fichier de sauvegarde potentiel;
- deux clés privées non exportables dans Android Keystore (signature et accord ECDH), dont les alias sont dérivés du namespace de l'application et d'un hash de l'identifiant;
- un registre chiffré de pairs de confiance et sa clé Android Keystore;
- des données locales de synchronisation, outbox, ACK et états de rejeu qui peuvent être liés à l'identité.

Le service expose la lecture de l'identité et la révocation de pairs. Le retrait local est orchestré par un journal AtomicFile reprenable et un backend concret. Il supprime les deux alias d'identité, le fichier d'identifiant et ses variantes AtomicFile, les fichiers trust/sync/revocation/replay, les payloads outbox et les alias AES dédiés, puis vérifie leur absence. Le gate durable et le journal de retrait sont conservés; les données personnelles restent hors périmètre.

## 3. Invariants de sécurité

- Ne jamais supprimer une clé privée avant d'avoir vérifié l'inventaire et l'état des opérations de synchronisation.
- Ne jamais prétendre qu'une révocation distante a été reçue sans ACK signé vérifié.
- Ne jamais effacer la mémoire personnelle ou les conversations dans une opération « identité uniquement ».
- Ne jamais recréer automatiquement une identité après une suppression partielle ou un échec.
- Ne jamais considérer la suppression d'un fichier comme preuve que les clés Android Keystore ont été supprimées.
- Toutes les opérations doivent être idempotentes et reprendre après interruption.

## 4. Flux obligatoire

### Étape A — Préparation non destructive
1. Charger l'identité existante sans en créer une nouvelle.
2. Afficher un inventaire lisible : appareil, état des pairs, éléments de synchronisation en attente, présence des alias, et données qui seront conservées.
3. Bloquer les nouvelles opérations de fédération/synchronisation pendant la transaction.
4. Exiger une confirmation forte de l'utilisateur, par exemple la saisie exacte de `RETIRER L'IDENTITÉ FÉDÉRÉE ORION`, puis une réauthentification locale lorsque disponible.
5. Si des envois sont en cours, attendre leur fin ou permettre l'annulation avant la phase irréversible.

### Étape B — Avertissement de portée distante
Le protocole existant sait révoquer un pair depuis l'identité locale, mais l'implémentation actuelle ne fournit pas de mécanisme complet et prouvé pour notifier tous les pairs que l'identité locale elle-même est retirée. Les pairs distants peuvent donc conserver une ancienne confiance jusqu'à expiration ou révocation par une procédure distincte.

L'écran doit annoncer explicitement cette limite. Ne jamais présenter la suppression locale comme une révocation globale.

### Étape C — Transaction de retrait locale

Ordre réellement appliqué par le coordinateur Android (gate-first) :

1. Acquérir `OrionFederationProcessLock.LOCK`, le verrou commun à toutes les opérations fédérées locales.
2. Persister le gate durable de fermeture de la fédération. Cette opération précède le journal : aucune nouvelle signature, création de clé, lecture/écriture de store, appairage ou synchronisation ne peut franchir le gate après sa fermeture.
3. Écrire le journal AtomicFile durable `PREPARING` avec identifiant de transaction et empreinte de l'identité ciblée; ne jamais y écrire de secret.
4. Attendre/constater l'absence d'opération fédérée en vol sous le verrou commun, puis supprimer les alias Keystore exacts de signature et ECDH de cette identité; vérifier leur absence par lecture du Keystore.
5. Supprimer de manière contrôlée le fichier d'identifiant appareil et ses variantes AtomicFile (`base`, `.bak`, `.new`).
6. Purger les entrées locales de confiance et les états de synchronisation liés à cette identité, y compris les payloads outbox et l'ancre de manifeste d'autorités, ainsi que leurs alias/fichiers chiffrés; vérifier leur absence.
7. Marquer la transaction `VERIFIED` uniquement après vérification de chaque élément inventorié. Le gate durable et le journal de retrait sont conservés.

Une erreur après la fermeture du gate laisse la fédération bloquée et le journal en état reprenable (`INCOMPLETE` si la transaction a commencé). Si le processus s'interrompt après l'écriture du gate mais avant la création du journal, la fédération reste volontairement fermée sans transaction reprenable : une reprise explicite avec l'identifiant appareil et la confirmation exacte est nécessaire. Aucun faux succès et aucune recréation automatique de clé.

## 5. Réinitialisation ultérieure

La création d'une nouvelle identité doit être une action séparée, après retrait complet vérifié. Elle génère de nouveaux identifiants et de nouvelles clés. Elle ne restaure pas automatiquement les anciennes relations de confiance.

## 6. Tests obligatoires avant livraison

- identité absente, présente et partiellement provisionnée;
- fichiers AtomicFile base et backup;
- alias Keystore manquant ou restant;
- interruption après chaque étape et reprise idempotente;
- outbox en attente / opération en vol;
- échec de suppression d'un alias;
- preuve que mémoire et conversations restent intactes;
- preuve qu'aucune identité n'est recréée automatiquement;
- vérification de l'état final par inventaire indépendant.

## 7. Décision actuelle

Le contrat, la primitive de suppression des clés, le coordinateur et le backend Android concret sont désormais intégrés. La façade et les stores fédérés partagent le même verrou de processus et vérifient le gate durable à chaque entrée publique. **Aucune clé, identité, mémoire ou donnée n'a été supprimée pendant le développement.** Restent à confirmer par build/tests sur appareil : reprise après interruption, purge effective de chaque fichier/alias, conservation des données personnelles et intégration d'un éventuel écran de gestion. La révocation distante reste distincte et ne peut être affirmée sans ACK signé.


## Implémentation du coordinateur — 16 décembre 2026

Le fichier `OrionIdentityRetirementCoordinator.kt` apporte désormais le journal AtomicFile et le moteur de progression/reprise avec étapes PREPARING, FEDERATION_BLOCKED, IDLE_CONFIRMED, KEYS_REMOVED, DEVICE_ID_REMOVED, FEDERATION_STORES_REMOVED, VERIFIED et INCOMPLETE. La confirmation exacte est `RETIRER L'IDENTITÉ FÉDÉRÉE ORION`. Un journal illisible échoue fermé.

**Limite importante :** le backend concret `AndroidOrionIdentityRetirementBackend` est maintenant raccordé au service d'identité et aux stores Android via `identityRetirementCoordinator()`. L'interface utilisateur de retrait n'est pas encore exposée. La procédure ne doit pas être déclenchée automatiquement ni sans confirmation exacte. La compilation et les tests instrumentés restent à effectuer avant toute utilisation réelle.


## Correctif de reprise — 16 décembre 2026

Le chemin `retire()` pouvait rencontrer un journal `INCOMPLETE` et transmettre directement cet état à `resume()`. Comme `INCOMPLETE` est déclaré après `VERIFIED` dans l'enum, les comparaisons ordinales pouvaient alors ignorer toutes les étapes et retourner un état incomplet sans retenter le backend. Le coordinateur normalise désormais `INCOMPLETE` vers `PREPARING` et persiste cette transition avant toute nouvelle opération. Une transaction déjà `VERIFIED` pour le même identifiant retourne son résultat au lieu de créer une seconde transaction de retrait.

Ce correctif répare un défaut de reprise du coordinateur; il ne constitue pas une preuve de reprise réelle, car le backend concret et les tests Android restent absents.


## Verrouillage commun des stores — 16 décembre 2026

Le commit a1eef4d remplace les verrous indépendants des magasins fédérés par OrionFederationProcessLock.LOCK, également utilisé par AndroidOrionFederationGate et la façade AndroidOrionFederationIdentityService. Les entrées publiques des magasins trust, sync journal, payload outbox, revocation outbox, peer replay, authenticated ACK replay et replay sequence vérifient le gate à l'intérieur du verrou commun. Le backend concret peut donc écrire le gate sous le même verrou : les opérations déjà dans leur section critique terminent d'abord; les suivantes sont refusées avant l'accès aux fichiers/Keystore.

Cette garantie est une lecture statique du code source, pas une preuve runtime. Le retrait reste une opération destructive et n'a pas été exécuté. Ne pas l'appeler sans confirmation exacte et sans tests sur appareil; ne pas confondre suppression locale avec révocation des copies distantes.


## Durcissement de l'implémentation — 16 décembre 2026

Le backend concret est maintenant raccordé à `AndroidOrionFederationIdentityService.identityRetirementCoordinator()`. Le verrou commun `OrionFederationProcessLock.LOCK` protège le gate, les opérations publiques des stores, l'émission des signatures, la dérivation de clés, la création du répertoire outbox, ainsi que la purge et la vérification finales.

Les chemins de fichiers sont vérifiés sans suivre les liens symboliques. Les écritures AtomicFile interrompues `.new` et sauvegardes `.bak` sont prises en compte pour le journal, le gate et l'identifiant appareil. La suppression de l'identifiant traite explicitement les trois variantes de fichier.

Les tests instrumentés couvrent maintenant les interruptions du journal de retrait, du gate et du fichier d'identité. Ils restent **non exécutés**. Aucun retrait réel n'a été lancé. La compilation, la reprise sur processus interrompu, la purge effective du Keystore et la préservation des données personnelles restent à prouver sur environnement Android. La révocation des copies distantes exige toujours un ACK signé distinct.


### Audit de la façade Keystore — 16 décembre 2026

Un audit a révélé qu'une utilisation directe de la classe publique `AndroidKeystoreFederationKeyStore` pouvait contourner le gate imposé par la façade de service. Les méthodes publiques qui créent, chargent, signent ou dérivent des secrets sont désormais protégées par le verrou de processus commun et vérifient le gate durable elles-mêmes. Les primitives internes de suppression/vérification restent accessibles au backend de retrait après fermeture du gate. Un test instrumenté vérifie que l'accès direct de signature et de chargement est refusé après blocage. Test non exécuté.


## Ordre gate-first et inventaire de l'ancre — 16 décembre 2026

Le coordinateur acquiert maintenant le verrou global de fédération et persiste le gate durable **avant** d'écrire le journal PREPARING/FEDERATION_BLOCKED ou d'entamer une suppression. Il réaffirme ce gate lors d'un retrait répété et avant toute reprise. Cela ferme la fenêtre où un arrêt entre l'écriture du journal et le verrouillage aurait pu laisser les opérations fédérées actives.

L'ancre du manifeste d'autorités est désormais reconnue comme un magasin fédéré : ses lectures et mises à jour vérifient le gate et utilisent le verrou partagé. Le backend inventorie tous les fichiers `orion-authority-anchor-*.enc` et les alias `orion.authority-anchor.*.aes256.v1`, y compris les namespaces distincts, puis vérifie leur absence.

La classe Keystore elle-même impose désormais le gate sur ses méthodes publiques de création, chargement, signature et dérivation; l'accès direct ne peut donc plus contourner la façade. Des tests instrumentés couvrent ces barrières, sans avoir été exécutés.
