# ORION portable-data transaction recovery

Status: implementation note for the JVM NIO adapter. This document does not claim
Android SAF support, hostile multi-user filesystem isolation, or power-loss
atomicity across multiple files.

## Publication protocol

The storage adapter uses one root-wide lease from session creation through
commit/rollback. A session lives under `.orion-staging/<bundle-id>-<random-id>/`
and contains:

- `payload/`: verified staged bytes;
- `backup/`: previous files moved aside during REPLACE;
- `transaction.journal`: bounded, canonical PREPARED write-ahead record;
- `COMMITTED`: zero-byte commit marker, created only after every publication
  rename has completed.

The journal records each canonical `data/<area>/...` destination, whether an
original existed, the original size/SHA-256 when applicable, and the intended
new size/SHA-256. It is not an authenticity mechanism; integrity/authenticity
of the bundle is handled by the higher-level manifest/signature verifier.

## Recovery decision table

Recovery processes entries in reverse publication order and refuses ambiguous
states rather than deleting an object based only on its path.

| Journal says | Backup | Staged payload | Live destination | Action |
| --- | --- | --- | --- | --- |
| Original existed | verified backup exists | either | absent or exact new payload | Remove exact new payload if present, restore verified backup |
| Original existed | absent | either | exact original fingerprint | Keep original; rename had not displaced it |
| Original existed | absent | either | missing or different bytes | Fail closed; preserve session |
| No original | absent | absent | exact intended new fingerprint | Remove exact published payload |
| No original | absent | present | absent | Keep staged payload; publication had not occurred |
| No original | absent | present | destination exists | Fail closed; preserve session |
| Any | malformed/unsafe | any | any | Fail closed; preserve session |
| Any | COMMITTED marker valid | any | published files | Keep live data; cleanup staging only |

An unexpected destination, symbolic link, missing original and backup, altered
backup, or mismatched payload fingerprint blocks recovery. A valid COMMITTED
marker takes precedence over a partially cleaned journal because cleanup removes
the journal before removing the marker.

## Immediate rollback correction

The commit error path now reconciles the filesystem from the durable PREPARED
journal rather than relying on in-memory lists populated after each rename.
This matters for the narrow sequence where a filesystem rename succeeds but an
exception occurs before the process can record that rename in memory. The same
fingerprint-checked recovery routine is used for immediate rollback and startup
recovery. If the journal was never published, no live-tree mutation could have
started and the unprepared staging session can be discarded by the coordinator.

## Filesystem trust boundary and residual risks

- The supplied root must be private ORION-owned storage, not a directory writable
  by unrelated users or processes. The OS file lock is advisory and only
  coordinates cooperating processes.
- Symlinks are checked with NOFOLLOW_LINKS and path components are checked
  before operations, but Java NIO path-based operations are not an atomic
  openat/renameat-style capability boundary. A hostile process able to mutate
  the root concurrently can still race checks (TOCTOU). Do not use this adapter
  for attacker-writable shared directories.
- The adapter uses same-root staging and rename operations; atomic rename is
  attempted and falls back when unsupported. A multi-file transaction is not
  made globally atomic to external readers.
- Directory fsync is best-effort and platform/provider dependent. Sudden power
  loss, storage-controller failure, filesystem corruption, or provider-specific
  rename semantics can exceed the guarantees of this implementation.
- Empty parent directories created during an interrupted publication may remain.
  They do not contain published file content and are intentionally not removed
  recursively during rollback.
- ZIP parsing, Android Storage Access Framework, Android Keystore integration,
  and physical-device validation remain separate work items.

## Validation status

The source and existing regression tests are present on the development branch.
The Kotlin/JVM compilation and JUnit/Gradle suites have not been executed in the
current environment. Android/NDK builds and Infinix device validation have not
been performed. Treat all of those as NOT RUN / NOT TESTED until actual results
are recorded.

## Deterministic fault-injection seam

The JVM NIO store now exposes an internal test-only injection seam. The ordinary public constructor still uses a no-op injector; production callers cannot configure the internal hook through the public API. Tests in the core module can inject a controlled exception at these transaction boundaries:

- AFTER_PREPARED_JOURNAL: after the PREPARED journal has been published, before live data changes;
- AFTER_ORIGINAL_BACKUP: immediately after an existing destination has been moved into backup;
- AFTER_PAYLOAD_PUBLISHED: immediately after a staged payload has been moved into the live data tree;
- BEFORE_COMMITTED_MARKER: after all file publications, before the commit marker;
- AFTER_COMMITTED_MARKER: after the commit marker exists.

This seam tests the synchronous error/rollback path deterministically. It is not equivalent to killing the process, removing power, or simulating storage-controller failure: those require process-level integration tests and device/filesystem testing.

Three regression tests currently exercise:
1. injected failure after backup move restores the original bytes;
2. injected failure after a new payload publication removes only the exact transaction payload;
3. injected failure after COMMITTED preserves the published file because the durable marker defines the commit point.

The seam is internal and deliberately narrow. Do not add callbacks that can mutate paths, journal bytes, or transaction entries; fault injection should only interrupt at named boundaries.

## Read-only portable-data integrity auditor

`PortableDataIntegrityAuditor` adds a separate, read-only scan of `data/`. It checks canonical area paths, regular-file types, symbolic links, per-area entry quotas, aggregate size, and a bounded file count. When the caller supplies an expected-file map, it also compares file sizes and SHA-256 values and reports missing or unexpected entries. Findings have stable machine-readable codes and deterministic path ordering.

The expected-file map is meaningful only when its metadata comes from a trusted local index or a signature-verified manifest. A digest calculated during the scan without a trusted prior value is merely an observation; it cannot prove authenticity or detect historical modification. The auditor does not repair, delete, quarantine, or rewrite files. It also does not yet provide a race-free snapshot against a hostile process modifying the tree during the scan; the root must remain private ORION-owned storage.

Five JVM tests cover a clean trusted-index audit, size/digest mismatch, invalid area paths, symlink rejection, and missing/unexpected file detection without modifying the target. Runtime execution remains pending.
## Non-mutating recovery planner

`PortableDataRecoveryPlanner` is a pure decision component. It consumes integrity findings, independently trusted expected metadata, and caller-supplied recovery candidates. It never opens a candidate, copies bytes, changes a file, or deletes anything.

A candidate is eligible only when its provenance is classified as a trusted local backup or a signature-verified archive, its target path is canonical, its declared size matches trusted expected metadata, and its SHA-256 matches the trusted expected digest exactly.

When multiple candidates match, the planner deterministically prefers a trusted local backup, then a signature-verified archive, and finally sorts by source identifier. Unverified candidates and candidates with mismatching fingerprints are never selected. If expected metadata is absent, the plan requires manual review.

This planner is not yet a repair executor. A future executor must re-open the chosen source through a constrained provider, stream it into isolated staging, recompute size and SHA-256 from the actual bytes, and publish it through a separate journaled transaction. Candidate trust labels are assertions supplied by the caller and must be backed by a trusted registry/verifier, not by archive metadata itself.

The integrity auditor's path parsing was aligned with the on-disk convention: filesystem-relative names are `data/<area>/...`, while the shared path policy accepts `<area>/...` after the `data/` prefix is removed.

Four planner tests cover deterministic source priority, rejection of unverified/mismatching copies, missing trusted metadata, and the no-op clean-audit case. Together with five auditor tests, nine tests are now present for integrity/recovery planning. Runtime execution remains pending.

## Registre de sources de récupération vérifiées — 29/11/2026

`PortableDataRecoverySourceRegistry` ajoute une première barrière concrète entre les sources candidates et le planificateur :

- L'enregistrement d'une sauvegarde locale consomme le flux fourni et calcule la taille + SHA-256 des octets réellement lus; il ne se contente pas des métadonnées annoncées par la source.
- L'enregistrement exige une référence attendue indépendante, un chemin `data/<area>/...` canonique, un identifiant source borné et un volume inférieur au quota de la zone.
- Toute source trop longue, tronquée, altérée, mal nommée ou interrompue pendant la lecture est rejetée et n'entre pas dans le registre.
- Les instantanés du registre sont déterministes et immuables côté appelant (liste triée, objets de données immuables); le registre ne conserve ni flux ni contenu de fichier.
- Le registre n'élève que des copies locales contrôlées au niveau des octets vers `TRUSTED_LOCAL_BACKUP`. Il ne fabrique aucune preuve `SIGNATURE_VERIFIED_ARCHIVE` : cette provenance doit venir du vérificateur Ed25519 déjà approuvé.
- Le registre en mémoire ne garantit pas que la source restera identique après son enregistrement. Un futur exécuteur devra rouvrir la source et recalculer la taille/SHA pendant la copie vers staging, puis vérifier à nouveau avant publication.

Cinq tests ciblés ont été ajoutés : enregistrement conforme, SHA divergent, flux trop long/tronqué, identifiant/chemin non canonique et erreur de lecture. Ils sont **AJOUTÉS / NOT RUN**. Aucun exécuteur de restauration ni mutation automatique de `data/` n'est introduit.


## Staging de récupération vérifiée — 29/11/2026

`PortableDataRecoveryStaging` transforme un candidat planifié en une copie temporaire vérifiée, sans publier ni remplacer de fichier live :

- Réouverture de la source via un lecteur à identifiant opaque; le composant ne résout jamais un chemin fourni par une archive.
- Validation du chemin cible `data/<area>/...`, de l'identifiant source, du niveau de confiance déclaré et de la correspondance candidat / empreinte attendue indépendante.
- Copie en flux vers un répertoire de session nouvellement créé sous une racine de staging dédiée; aucune écriture dans `data/`.
- Application pendant la lecture du plafond de taille attendu et du quota configuré.
- Calcul du SHA-256 sur les octets de la source, puis seconde lecture du fichier staged pour vérifier à nouveau taille et empreinte sur le contenu réellement persisté.
- Flux trop long, tronqué, altéré, lecture impossible ou échec de read-back : suppression best-effort de la seule session temporaire et propagation de l'erreur.
- Le résultat est un objet `AutoCloseable`; sa fermeture retire uniquement sa session privée. Il n'expose aucune méthode de publication.

`PortableDataRecoveryBatchStaging` prépare ensuite une liste de plans comme une unité :
- cibles uniques et plans tous résolus avant création de staging;
- ordre de préparation déterministe par chemin cible;
- validation de l'identité des candidats, de l'empreinte attendue et du budget agrégé;
- si une seule source échoue, toutes les sessions déjà préparées sont fermées et supprimées; aucun lot partiel n'est retourné;
- le lot prêt reste temporaire et doit être fermé par l'appelant après usage.

Huit tests supplémentaires sont présents : cinq tests du staging unitaire (read-back, non-modification de data/, divergence, taille, source interrompue et nettoyage) et trois tests du staging par lot (ordre déterministe, nettoyage global sur échec, refus d'un plan non résolu). Les tests de lot couvrent trois scénarios; le total des tests de ces deux composants est **8**. Ils sont **AJOUTÉS / NOT RUN**.

### Limites explicites
- Le lecteur source doit garantir que l'identifiant opaque résout la source voulue; ce composant ne prouve pas la provenance cryptographique.
- Le statut de confiance du candidat reste à authentifier par le registre / vérificateur d'origine; le staging prouve les octets et leur correspondance, pas l'identité de l'auteur.
- Le staging est isolé par convention et contrôles de chemin, mais n'est pas une frontière de sécurité contre un processus hostile disposant de droits d'écriture sur la racine.
- Pas de publication, de remplacement, de restauration live, d'adaptateur SAF Android, ni d'intégration à un journal de réparation dédiée.
- Le nettoyage explicite repose sur `close()`; l'application devra garantir sa fermeture via `use` / `try-finally`. Un arrêt brutal peut laisser un dossier temporaire qui devra être recensé par un futur nettoyeur de sessions.
- Kotlin/JUnit/Gradle, Android/NDK, tests de processus après crash et Infinix : **NOT RUN / NOT TESTED**.

## Gestion du cycle de vie des sessions de récupération — 29/11/2026

`PortableDataRecoverySessionManager` gère la période entre la préparation vérifiée
d'un lot et son éventuelle remise à un composant appelant :

- États explicites : `READY`, `CLAIMED`, `CLOSED`, `EXPIRED`.
- Durée de vie bornée (15 minutes par défaut, maximum 24 heures) et capacité
  configurable (4 sessions READY par défaut, maximum 64).
- `register` conserve la propriété du lot dans le gestionnaire; `claim` transfère
  cette propriété une seule fois. Le composant qui reçoit le lot doit ensuite le
  fermer explicitement.
- `closeSession`, expiration et fermeture du gestionnaire nettoient les lots
  encore détenus. Les sessions déjà réclamées ne sont jamais fermées par le
  gestionnaire, car leur propriété a été transférée.
- `inspect` et `list` exposent uniquement des instantanés immuables et triés,
  sans fournir de chemin de publication ni de capacité de mutation de `data/`.
- Le temps injecté doit être monotone; les horloges civiles sujettes aux
  corrections NTP ou aux changements manuels ne doivent pas servir au TTL.

Cinq tests ciblés ont été ajoutés : transfert de propriété à usage unique,
expiration, fermeture idempotente, capacité et arrêt du gestionnaire.
Ils sont **AJOUTÉS / NOT RUN**.

### Limites et garde-fous
- Ce gestionnaire ne publie, ne restaure et ne supprime aucun fichier dans
  `data/`; il ne fait qu'administrer la durée de vie des lots déjà préparés.
- Les sessions ne sont pas persistées entre redémarrages. Après arrêt brutal,
  un futur nettoyeur devra inventorier les répertoires de staging orphelins avec
  des règles d'âge, d'identité et de confinement strictes.
- La remise d'un lot (`claim`) ne vaut pas autorisation de restauration. Un
  futur exécuteur devra encore revérifier les empreintes, acquérir le verrou
  racine et publier par le protocole journalisé existant.
- Les tests JUnit/Gradle, compilation Kotlin complète, Android/NDK, SAF et
  validation sur Infinix restent **NOT RUN / NOT TESTED**.


## Planification préalable de capacité de stockage — 29/11/2026

`PortableDataStorageCapacityPlanner` fournit un préflight pur et déterministe
pour les imports, sauvegardes, staging de récupération, importations de modèles
et migrations :

- Entrées explicites : espace libre observé, volume utile attendu, surcoût
  temporaire, réserve de sécurité, volume data/ actuel, ajouts par zone et
  horodatage de la mesure.
- Refus d'une mesure trop ancienne afin d'éviter de décider sur un espace libre
  devenu obsolète.
- Calcul protégé contre les valeurs négatives et les débordements de `Long`.
- Distingue le quota par fichier (taille du plus grand fichier entrant dans
  chaque zone) du volume total ajouté à cette zone; les deux notions ne sont
  pas interchangeables.
- États de résultat stables : `READY`, `INSUFFICIENT_FREE_SPACE`,
  `DATA_BUDGET_EXCEEDED`, `AREA_QUOTA_EXCEEDED`, `INVALID_REQUEST`,
  `STALE_SNAPSHOT`.
- Rapport explicite : capacité disponible après réserve, volume estimé,
  volume projeté, budget restant, zone limitante et raisons lisibles.

Sept tests ciblés ont été ajoutés pour capacité suffisante, réserve insuffisante,
quota par fichier, mesure obsolète, débordement, entrée négative et budget global.
Ils sont **AJOUTÉS / NOT RUN**.

### Limites et garde-fous

- Le planificateur n'interroge pas le système de fichiers, ne réserve pas
  l'espace et ne démarre aucune écriture.
- Le résultat `READY` est une estimation, pas une garantie : un autre processus
  peut consommer l'espace après le relevé. L'adaptateur concret doit refaire
  une mesure immédiatement avant l'écriture et gérer proprement un échec
  d'espace disque en cours d'opération.
- Les volumes par zone représentent des ajouts agrégés; le contrôle du quota
  par entrée utilise séparément la taille du plus grand fichier entrant.
- Aucun branchement Android Storage Access Framework, Windows ou Termux n'est
  encore revendiqué.
- Compilation Kotlin/JVM, JUnit/Gradle, Android/NDK et validation Infinix :
  **NOT RUN / NOT TESTED**.


## Exécuteur de restauration conditionnelle — extension du 29/11/2026

Ajout de `PortableDataRecoveryTransactionExecutor` comme dernière barrière entre
un lot staged et un futur adaptateur de publication transactionnelle.

- Réconcilie les décisions du plan avec le lot préparé : cibles uniques, même
  nombre de fichiers, source sélectionnée identique, taille/SHA attendus exacts.
- Revalide sur disque chaque fichier staged immédiatement avant publication :
  fichier régulier sans lien symbolique, taille exacte et SHA-256 recalculé.
- Refuse les plans avec cible à examiner manuellement ou sans copie vérifiée.
- Distingue publication, absence de réparation, plan invalide, contenu staged
  altéré, conflit live et échec du publisher.
- Transmet une liste immuable de commandes de publication à un contrat
  `PortableDataRecoveryPublisher`.

### Frontière de sécurité non négociable

Le publisher n'est qu'un contrat : aucun adaptateur concret de restauration
n'est encore implémenté. Tout futur publisher doit acquérir le même verrou de
racine que `PortableDataFileSystemStore`, comparer l'état courant de chaque
cible à son état attendu au moment de l'audit, refuser toute modification
concurrente, puis utiliser le journal PREPARED/COMMITTED existant. Il ne doit
pas appeler un remplacement aveugle de type `REPLACE_EXISTING`.

L'exécuteur ne supprime pas les fichiers staged et ne modifie pas `data/`.
Quatre tests ont été ajoutés : lot conforme, contenu staged modifié, plan non
résolu et conflit live rapporté. **NOT RUN**.

Compilation Kotlin/JVM, JUnit/Gradle, intégration du publisher, crash réel,
Android/SAF/NDK et validation Infinix : **NOT RUN / NOT TESTED**.


## Centre de santé des données portables — extension du 29/11/2026

Ajout de `PortableDataHealthCenter`, agrégateur en lecture seule au-dessus de
`PortableDataIntegrityAuditor`.

- Produit un rapport horodaté avec niveau global, fichiers/volume inspectés,
  nombre d'anomalies, catégories triées par code stable et chemins concernés.
- Niveaux : `HEALTHY`, `NOTICE`, `WARNING`, `CRITICAL`.
- Les incohérences d'empreinte/taille, racines absentes ou incorrectes et liens
  symboliques sont classés CRITICAL.
- Les quotas, chemins invalides, entrées inattendues/manquantes et erreurs de
  lecture sont classés WARNING.
- Recommandations déterministes adaptées aux anomalies, sans lancer de réparation.
- Si aucun index de confiance n'est fourni, le rapport précise qu'un audit
  structurel propre ne prouve pas l'authenticité historique des fichiers.

Quatre tests ajoutés : arbre sain sans index, racine data absente, regroupement
des anomalies SHA/missing et horodatage négatif. **NOT RUN**.

Le centre ne modifie, ne supprime, ne met en quarantaine et ne restaure aucun
fichier. Les audits restent soumis aux limites de cohérence d'un parcours
filesystem non atomique face aux modifications concurrentes.

## Inspection en lecture seule des sessions de staging orphelines — 29/11/2026

`PortableDataOrphanStagingInspector` ajoute une inspection bornée du dossier
`.orion-staging`. Elle classe les sessions comme commit en attente de nettoyage,
journal PREPARED nécessitant récupération, rollback échoué, session incomplète
sans journal, ou métadonnées dangereuses/incohérentes.

Garanties :
- aucune suppression, réparation, publication ou mutation de `data/` ;
- vérification des liens symboliques, types de fichiers, taille du journal et
  décodage strict du journal transactionnel v2 ;
- limites configurables sur le nombre de sessions et les entrées par session ;
- résultat explicitement tronqué si le plafond de sessions est atteint.

Limites : l'inspection ne prend pas le verrou transactionnel racine et ne fournit
donc pas de snapshot atomique face à un import concurrent. Pour un diagnostic
stable, exécuter lorsque les imports sont arrêtés. Une classification n'autorise
jamais à elle seule une restauration ou un nettoyage automatique. Les fichiers
sont préservés en toutes circonstances.

## Index canonique des empreintes attendues — 29/11/2026

`PortableDataTrustedIndexCodec` sérialise les références taille/SHA-256 utilisées
par l'auditeur d'intégrité. Le format v1 est déterministe, trié par chemin,
strictement UTF-8, limité à 4096 entrées et 1 Mio, avec chemins `data/`
canoniques, tailles décimales canoniques et empreintes SHA-256 minuscules.

Le décodeur rejette les entrées dupliquées, l'ordre non canonique, les chemins
hors politique, les nombres invalides, le Base64URL non canonique, les empreintes
invalides, l'UTF-8 malformé et les octets supplémentaires.

**Limite de sécurité essentielle :** le codec ne signe ni ne chiffre l'index.
La canonicalisation ne prouve pas la provenance. L'appelant ne doit utiliser
l'index comme référence de confiance qu'après lecture depuis un stockage local
protégé ou validation cryptographique (par exemple signature Ed25519 via le
mécanisme existant). Ne jamais faire confiance à un index simplement parce que
son décodage réussit.


## Index d'intégrité signé et versionné

Le codec `PortableDataTrustedIndexCodec` sérialise les couples chemin/taille/SHA-256, mais ne constitue pas une preuve d'authenticité. `PortableDataTrustedIndexEnvelope` ajoute une enveloppe Ed25519 canonique autour de cet index :

- génération strictement positive et horodatage strictement positif ;
- empreinte SHA-256 de la clé publique épinglée, sans accepter de clé fournie par l'enveloppe ;
- signature Ed25519 des octets canoniques contenant l'en-tête, la version, la génération, l'horodatage, l'identifiant de clé et l'index encodé ;
- parsing UTF-8 strict, Base64URL canonique, taille maximale bornée et validation complète de l'index interne ;
- vérification de signature avant de retourner les métadonnées attendues à l'auditeur ;
- rejet si la génération est inférieure au plancher `minimumGeneration` fourni par l'appelant.

**Frontière de confiance et anti-rollback :** la clé publique doit être épinglée par une configuration de confiance externe à l'archive. Le plancher de génération doit lui-même être conservé dans un stockage protégé et mis à jour de façon atomique après acceptation d'une nouvelle baseline. Si l'appelant passe une constante ou relit ce plancher depuis le même fichier non protégé, cela ne fournit aucune protection anti-rollback durable. Cette extension ne crée pas encore de keystore Android, de gestion de clés, de rotation/révocation, ni de stockage atomique de la baseline. Elle ne modifie pas automatiquement les données et ne lance pas d'audit.

Tests ajoutés : aller-retour signé avec clé épinglée, refus d'une autre clé, altération, génération ancienne et paire de clés incohérente. **NOT RUN** : compilation Kotlin/JVM et JUnit/Gradle.


## Persistance atomique de la baseline signée

`PortableDataTrustedIndexStore` ajoute une persistance locale du fichier `.orion-integrity/trusted-index.orion` :

- toute baseline est vérifiée avec la clé publique épinglée avant écriture ;
- les octets fournis par l'appelant sont copiés une seule fois, puis les mêmes octets immuables sont vérifiés et persistés ;
- la génération doit être strictement supérieure à la baseline actuellement lisible et vérifiée ;
- l'écriture passe par un fichier temporaire privé, `FileChannel.force(true)`, puis un renommage `ATOMIC_MOVE` ; si le système de fichiers ne prend pas en charge le renommage atomique, l'opération échoue au lieu de dégrader silencieusement la garantie ;
- le répertoire et le fichier sont contrôlés contre les liens symboliques et les types inattendus ; permissions POSIX propriétaire uniquement lorsque disponibles ;
- lecture et écriture utilisent le verrou racine partagé avec le stockage portable ORION.

**Limites de sécurité à ne pas masquer :**
- Le verrou racine est consultatif et ne protège pas contre un processus hostile qui possède les droits d'écriture sur la racine ORION. Le répertoire doit rester privé.
- Le forçage du fichier est demandé; le forçage du répertoire est best-effort et dépend du système de fichiers. Cela ne constitue pas une garantie contre toute panne matérielle.
- La génération courante dans ce même fichier empêche les régressions accidentelles lors d'une utilisation coopérative, mais un attaquant pouvant restaurer une ancienne copie valide du fichier peut rejouer une ancienne baseline signée. Pour une vraie résistance anti-rollback, l'appelant doit fournir `minimumGeneration` depuis un compteur indépendant protégé (par exemple stockage Android Keystore/StrongBox si disponible, ou un service de confiance explicitement appairé). Ce compteur protégé n'est pas encore implémenté.
- Le store ne génère, n'exporte, ne tourne et ne révoque aucune clé. Il n'a pas encore d'adaptateur Android Keystore ni d'UI de récupération.
- Aucun audit n'est lancé automatiquement et aucune donnée métier n'est modifiée.

Tests ajoutés : sauvegarde/lecture signée, génération strictement croissante, mauvaise clé, baseline corrompue non écrasée et chemin symbolique. **NOT RUN** : compilation Kotlin/JVM, JUnit/Gradle et validation Android/appareil.


## Versionnement des données et planification de rétention

Deux composants purs sont ajoutés pour préparer un historique de snapshots sans introduire de suppression automatique.

### `PortableDataVersionManifestCodec`
- Décrit un snapshot par identifiant 128-bit hex, génération, date de création, parent facultatif et liste des fichiers attendus (taille + SHA-256).
- Sérialisation déterministe, tri lexical des chemins, UTF-8 strict, Base64URL sans padding et nombres décimaux canoniques.
- Rejette les identifiants invalides, parents auto-référencés, chemins non canoniques, doublons/ordre invalide, empreintes incorrectes, tailles négatives, quotas par zone dépassés et volume agrégé supérieur à 4 GiB.
- Taille maximale 1 MiB et 4096 entrées.
- **Le codec n'authentifie pas le manifeste** : les octets doivent être signés ou transportés dans un bundle dont la signature a été vérifiée avant toute confiance.

### `PortableDataVersionRetentionPlanner`
- Planification pure selon le nombre maximal de snapshots, budget total et nombre de versions récentes à conserver.
- Les snapshots épinglés (pinned) ne sont jamais proposés pour suppression.
- Priorité déterministe aux versions épinglées et aux générations les plus récentes.
- Signale les situations où les snapshots épinglés dépassent le nombre maximal ou le budget.
- Produit uniquement des identifiants candidats à la rétention/prune ; `performedDeletion` est toujours `false`.
- Aucune lecture disque, suppression, déplacement ou mutation n'est effectuée.

La suppression future devra être un workflow distinct : confirmation explicite, sauvegarde vérifiée, verrou racine, contrôle de références (parent/enfants), journal transactionnel, puis suppression réversible ou mise en quarantaine. Les snapshots épinglés et la dernière baseline vérifiée devront rester protégés.

Tests ajoutés : round-trip déterministe et validation stricte du manifeste ; conservation des versions épinglées, priorité aux versions récentes, budgets et limites invalides. **NOT RUN** : compilation Kotlin/JVM et JUnit/Gradle.


## Versionnement immuable et planification de rétention

`PortableDataVersionManager` introduit un format déterministe `ORION-DATA-VERSION` v1 pour décrire un snapshot logique de `data/` :

- génération strictement positive, horodatage, parent optionnel, état épinglé et empreintes taille/SHA-256 de chaque fichier ;
- chemins canoniques `data/<area>/...`, quotas par fichier et budget total, maximum 4096 entrées et 1 MiB ;
- identifiant de version calculé comme SHA-256 du corps canonique, avec tri déterministe et parsing UTF-8/Base64URL strict ;
- refus des identifiants incohérents, chemins invalides, tailles non canoniques, doublons/non-tri et données altérées ;
- comparaison de deux snapshots : fichiers ajoutés, modifiés, supprimés et inchangés ;
- planification de rétention : conserve les N versions les plus récentes, les versions épinglées et celles dans la période minimale de conservation.

**Frontière fonctionnelle :** un identifiant SHA-256 est un identifiant de contenu, pas une signature. Le format de version doit être authentifié séparément avant de servir de référence fiable. Le composant est pur : il ne crée pas de copie de fichiers, ne prend pas de snapshot physique, ne supprime rien, ne déplace rien et n'exécute pas les propositions de rétention. Les éléments `eligibleForPruning` sont uniquement des suggestions qui exigent un futur moteur transactionnel et une autorisation explicite. Les snapshots ne garantissent pas à eux seuls une cohérence atomique si des fichiers changent pendant leur collecte ; le futur Snapshot Engine devra utiliser un verrou ou une stratégie de snapshot cohérente et revalider les empreintes.

Tests ajoutés : round-trip et identité stable, refus de corruption/chemins/empreintes invalides, diff ajouté-modifié-supprimé-inchangé, rétention avec versions épinglées et récentes, historique désordonné/politique invalide, historique vide. **NOT RUN** : compilation Kotlin/JVM, JUnit/Gradle et tests sur appareils.


## Planification des sauvegardes incrémentales

`PortableDataIncrementalBackupPlanner` compare un index courant de taille/SHA-256 avec un manifeste de snapshot précédent déjà validé :

- `COPY_NEW` : fichier absent de la version précédente ;
- `COPY_CHANGED` : taille ou empreinte différente ;
- `REUSE_PREVIOUS_VERSION` : contenu identique, référence possible à l'objet immuable du snapshot antérieur ;
- `RECORD_REMOVAL` : tombstone logique pour un fichier qui n'existe plus dans l'index courant.

Le plan est trié de façon déterministe et calcule séparément les octets à copier, les octets réutilisables et les suppressions logiques. Il contrôle les chemins canoniques, empreintes, tailles, quotas par fichier, maximum 4 096 entrées et budget total configurable. Sans baseline précédente, il produit un plan de sauvegarde complète.

**Sécurité et limites :** le planner ne lit ni ne copie les fichiers. L'index courant doit provenir d'un audit effectué avec une référence fiable, et le manifeste précédent doit être authentifié avant utilisation. Le futur exécuteur devra re-lire et re-hasher chaque fichier à copier, puis vérifier que les objets réutilisés existent toujours et correspondent à leurs empreintes. Les tombstones ne suppriment aucun fichier ni objet historique. Aucun stockage content-addressed, garbage collector, snapshot physique ou restauration n'est implémenté ici.

Cinq tests ajoutés : différentiel new/changed/reuse/removal, sauvegarde complète sans baseline, index courant invalide, baseline invalide, quotas/limites et déterminisme. **NOT RUN** : compilation Kotlin/JVM, JUnit/Gradle, Android/NDK et validation Infinix.


## Moteur de snapshots physiques et objets immuables

`PortableDataSnapshotStore` ajoute un premier adaptateur JVM opérationnel pour matérialiser les snapshots sur disque :

- capture sous le verrou racine partagé avec les transactions d'import ;
- parcours de `data/` limité aux fichiers réguliers et chemins canoniques, refus des liens symboliques et entrées non régulières ;
- respect des quotas par zone, du maximum de 4 096 fichiers et du budget total configurable ;
- calcul SHA-256 en flux pendant la copie vers un fichier temporaire, synchronisation du contenu, puis publication atomique sous `.orion-snapshots/objects/<sha256>.blob` ;
- déduplication : un objet déjà présent n'est réutilisé qu'après relecture et vérification réelle de sa taille et de son SHA-256 ;
- manifeste `ORION-DATA-SNAPSHOT` publié en dernier sous `.orion-snapshots/manifests/<snapshotId>.manifest`, avec génération monotone et lien vers le parent précédent ;
- refus d'étendre l'historique si un manifeste existant est malformé, si la chaîne parent/génération est incohérente ou si un objet réutilisé est corrompu ;
- méthode `verifySnapshot` qui revalide chaque objet référencé ; `listSnapshots` ne retourne pas d'historique si la chaîne des manifestes est incohérente.

**Comportement en cas d'échec :** les objets nouvellement publiés avant l'échec du manifeste peuvent rester orphelins. Ils ne sont jamais effacés automatiquement. La liste `orphanObjectIds` les signale dans le résultat lorsque l'opération échoue après leur publication. La publication du manifeste exige `ATOMIC_MOVE` ; aucun repli silencieux non atomique n'est effectué.

**Limites :** adaptateur Java NIO/JVM uniquement, pas Android SAF ni intégration UI. Le verrou protège les écrivains ORION coopératifs ; un processus externe qui modifie directement `data/` peut encore créer une course, même si taille, date de modification et identité de fichier sont contrôlées après copie. Le stockage doit rester privé. Les manifestes locaux ne sont pas signés par ce composant : l'authentification et l'anti-rollback nécessitent les mécanismes de confiance existants et un compteur protégé indépendant. La durabilité des répertoires dépend du système de fichiers. Aucun garbage collector, restauration, chiffrement ou synchronisation distante n'est exécuté.

Six tests ajoutés : création/vérification, réutilisation d'objets et lien parent, détection d'objet corrompu, rejet des liens symboliques, refus d'historique corrompu et snapshot vide. **NOT RUN** : compilation Kotlin/JVM, JUnit/Gradle, tests Android/NDK et validation matérielle.


## Planificateur de restauration depuis snapshots immuables — 29/11/2026

`PortableDataSnapshotRestorePlanner` prépare une restauration complète ou
sélective depuis un manifeste de snapshot dont l'intégrité a déjà été vérifiée.

- Le plan refuse tout snapshot non vérifié, identifiant/génération invalide,
  index live malformé, sélection vide ou chemin absent du snapshot.
- Les chemins demandés sont canoniques et limités à `data/<zone>/...`.
- Les fichiers absents deviennent `CREATE`; les fichiers live identiques
  deviennent `KEEP_IDENTICAL`; les contenus différents deviennent
  `CONFLICT` par défaut.
- Le remplacement n'est proposé qu'avec la politique explicite
  `REPLACE_EXISTING`.
- Chaque opération transporte une précondition live : cible attendue absente,
  ou taille + SHA-256 exacts du fichier live attendu. Un futur publisher doit
  comparer cette précondition sous le verrou racine juste avant le commit
  transactionnel; un remplacement aveugle est interdit.
- Le plan calcule séparément les octets à écrire et ceux déjà présents, et
  fournit la liste déterministe des conflits.

Le planner est pur : il ne lit pas les objets snapshot, ne copie aucun fichier,
ne réserve pas d'espace, ne prend pas de verrou et ne modifie jamais `data/`.
L'appelant doit exécuter `verifySnapshot(snapshotId)` immédiatement avant
la planification, puis revalider les objets et l'espace disponible au moment
de l'exécution.

Huit tests ciblés ont été ajoutés : création, conservation identique, conflit
par défaut, remplacement explicite avec précondition CAS, sélection invalide,
snapshot non vérifié, index live invalide et ordre déterministe. **NOT RUN**.

**Non implémenté** : résolution des objets snapshot vers le staging, publisher
concret, commit multi-fichier, rollback/reprise, interface Android SAF, export
ZIP, chiffrement et synchronisation. Aucun fichier live n'est restauré par
cette extension. Compilation Kotlin/JVM, JUnit/Gradle, Android/NDK et
validation Infinix : **NOT RUN / NOT TESTED**.


### Inspection des objets snapshot et planification GC non destructive — 29/11/2026
- Ajout de `PortableDataSnapshotObjectInspector` : inspection bornée du magasin d'objets et des manifestes, sous le verrou racine partagé.
- Vérifie les manifestes canoniques, l'unicité des générations/identifiants et la chaîne parentale; recense les empreintes référencées par tous les snapshots.
- Pour chaque objet référencé, vérifie l'existence, la taille et le SHA-256 réel en streaming. Détecte les objets manquants, altérés, non référencés, noms invalides, entrées non sûres, fichiers temporaires et manifestes malformés.
- Limites réglables et bornées : 10 000 manifestes, 100 000 objets, budget de hachage maximal configurable. Un scan interrompu par limite est explicitement SCAN_INCOMPLETE, jamais présenté comme complet.
- L'inspecteur ne supprime ni ne répare aucun objet. Il prend le verrou partagé; l'ouverture de ce verrou peut créer le fichier de coordination `.orion-staging/.root.lock`, mais aucun contenu `data/`, objet snapshot ou manifeste n'est modifié.
- Ajout de `PortableDataSnapshotObjectGcPlanner`, planificateur pur : propose uniquement des identifiants non référencés, non épinglés et plus anciens que le délai de grâce, dans un budget total borné. Les timestamps futurs/inconnus, doublons, métadonnées invalides et objets récents sont exclus.
- Les décisions indiquent explicitement le motif de conservation ou d'éligibilité, y compris le dépassement du budget. `performedDeletion` reste toujours false.
- 5 tests GC et 5 tests d'inspection ajoutés : objets orphelins conservés, références absentes, corruption hash, répertoire symbolique, limites de scan, épinglage, âge minimum, budget, métadonnées invalides et ordre stable. **NOT RUN**.
- Aucun garbage collector effectif n'est implémenté. Toute suppression future devra exiger un scan complet immédiatement précédent, un verrou racine exclusif, une nouvelle vérification de non-référence, une autorisation explicite et un protocole résistant aux interruptions. Les scans restent non atomiques contre les processus externes non coopératifs.
- Kotlin/JVM, JUnit/Gradle, Android/NDK/SAF et validation Infinix : **NOT RUN / NOT TESTED**.


## Snapshot restore payload staging — 29/11/2026

`PortableDataSnapshotRestoreStaging` now materializes a READY snapshot restore
plan into a private session under `.orion-staging` without publishing to live
`data/`:

- Acquires the shared root lock for manifest/object verification and staging.
- Re-reads and decodes the canonical stored manifest; snapshot ID, generation,
  and every planned file fingerprint must match the persisted snapshot.
- Revalidates every object referenced by the complete snapshot, not merely the
  selected subset, before creating a batch.
- Checks each operation's action and compare-and-swap metadata. CREATE must
  expect an absent target; REPLACE must carry an exact existing-file
  fingerprint; KEEP_IDENTICAL must match the snapshot fingerprint.
- Copies only CREATE/REPLACE payloads to a unique staging session, enforces
  the exact manifest size during streaming, computes SHA-256, checks source
  identity/metadata before and after the read, forces the staged file, then
  re-reads and verifies the staged bytes.
- Returns an AutoCloseable batch. Closing removes only that session. The class
  exposes no publish operation and never mutates live data or snapshot objects.

Five focused tests were added for byte-accurate staging and live-data
preservation, corrupt object rejection, stale plan rejection, KEEP_IDENTICAL
no-op staging, and unresolved conflict rejection. **ADDED / NOT RUN**.

**Remaining boundary:** there is still no concrete snapshot restore publisher.
The future publisher must re-check live target absence or exact size/SHA
preconditions under the root lock and use the durable PREPARED/COMMITTED
journal transaction. This staging component alone is not a restore operation.
It is JVM NIO only; Android SAF, compilation, JUnit/Gradle and Infinix
validation remain **NOT RUN / NOT TESTED**.


## Persistance des épingles de snapshots — 29/11/2026

`PortableDataSnapshotPinStore` ajoute un registre local durable des snapshots
protégés par l'utilisateur ou par une future politique de rétention :

- Format `ORION-SNAPSHOT-PINS` v1 canonique, trié, UTF-8 strict, maximum
  10 000 identifiants et 256 Kio.
- Lecture et mise à jour sous le verrou racine partagé.
- Une épingle ne peut être ajoutée que si le manifeste du snapshot et tous ses
  objets référencés passent une vérification réelle taille/SHA-256.
- Écriture dans un temporaire du même répertoire, `force(true)`, puis
  renommage atomique obligatoire; aucun repli non atomique.
- Les registres malformés, chemins symboliques, fichiers inattendus et
  identifiants invalides bloquent la lecture ou la mutation.
- `pin` et `unpin` sont idempotents et `listPinned` retourne un ordre stable.

Cinq tests ciblés ajoutés : persistance entre instances, idempotence,
désépinglage, refus d'un snapshot corrompu, registre malformé et lien
symbolique. **ADDED / NOT RUN**.

Le registre est local au système de fichiers JVM et n'est pas encore relié
automatiquement aux planners de rétention/GC. La suppression effective des
snapshots reste absente et non automatique. Android Keystore, SAF, tests
Gradle/JUnit et validation Infinix : **NOT RUN / NOT TESTED**.


### Raccordement des épingles au planificateur de rétention
- `PortableDataSnapshotPinStore.planRetention` lit le registre des épingles et
  l'historique des manifestes sous un seul verrou racine, puis injecte le statut
  pinned dans `PortableDataVersionRetentionPlanner`.
- Refuse un manifeste temporaire/malformé, une chaîne parentale incohérente ou
  une épingle orpheline; aucun plan ne doit ignorer silencieusement une épingle.
- Deux tests supplémentaires ajoutés : une ancienne version épinglée reste
  conservée même si elle n'est pas récente, et une épingle vers un manifeste
  absent bloque le plan. **ADDED / NOT RUN**.
- Le résultat reste une proposition non destructive. Aucun manifeste ni objet
  n'est supprimé; une future purge devra revalider les références et obtenir
  une autorisation distincte.
