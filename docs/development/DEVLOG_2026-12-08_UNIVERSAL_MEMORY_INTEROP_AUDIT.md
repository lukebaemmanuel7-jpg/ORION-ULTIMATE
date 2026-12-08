# Audit d'interopérabilité de la mémoire universelle — 8 décembre 2026

## Portée et méthode

Audit statique de la branche `convergence/orion-unified-20261208`, à partir des sources Kotlin, Android et Python réellement présentes dans l'arbre Git. Aucun test, build Gradle, test Android ou test sur appareil n'a été exécuté pendant cet audit.

## Ce qui existe déjà

### Contrat CORE

`orion-core/.../UniversalMemoryRepository.kt` définit un contrat commun avec les domaines PERSONAL, KNOWLEDGE, CONVERSATION, DOCUMENT, TASK et SYSTEM, les enregistrements, empreintes, recherches, écritures et suppressions.

Le coordinateur Kotlin normalise les champs, calcule l'empreinte SHA-256 et l'identifiant déterministe lié au domaine. Il impose une demande explicite et le réglage de confidentialité pour les écritures PERSONAL.

### Format portable

`orion-core/.../PortableFileUniversalMemoryRepository.kt` et `termux-runtime/orion_memory.py` implémentent tous deux le format binaire version 1 :
- magic `ORION-MEMORY` ;
- version entière 1 en big-endian ;
- chaînes UTF-8 précédées de leur longueur sur 4 octets big-endian ;
- domaine, catégorie, sujet, contenu, source, tags, horodatages, importance et empreinte dans le même ordre ;
- SHA-256 du corps ajouté en suffixe ;
- domaines et répertoires correspondants : memory/personal, knowledge/knowledge, conversations/conversation, documents/document, tasks/task et security/system.

Le code Python reproduit explicitement le tri des tags par unités UTF-16 pour correspondre à l'ordre Kotlin. C'est une base crédible d'interopérabilité, mais pas encore une preuve d'interopérabilité : aucun test de vecteur commun Kotlin↔Python n'a été trouvé dans l'arbre inspecté.

Attention : le SHA-256 suffixé est un contrôle d'intégrité non authentifié, pas un chiffrement ni un MAC. Il ne remplace pas le chiffrement au repos ni l'authentification des messages de synchronisation.

### Stockage Android actuellement utilisé

`AndroidEncryptedOrionMemoryRepository.kt` implémente bien `UniversalMemoryRepository`, mais son autorité durable reste un journal chiffré Android Keystore basé sur les faits `OrionMemoryFact`. Les métadonnées universelles sont encodées dans des tags réservés. Ce journal n'est pas un dossier de fichiers `.ormem` lisible directement par l'adaptateur Python.

Le code Android indique lui-même que les transferts portables passent par l'archive chiffrée de `OrionDataBackupManager`. Il ne faut donc pas annoncer que le stockage Android et le stockage Termux sont déjà un même magasin physique ou qu'ils partagent directement les mêmes fichiers.

### Synchronisation Termux actuellement disponible

Les modules `orion_sync_batch.py`, `orion_sync_protocol.py` et `orion_sync_apply.py` préparent, authentifient et appliquent des lots de mémoire. La première version n'autorise que KNOWLEDGE, DOCUMENT et TASK. PERSONAL, CONVERSATION et SYSTEM sont exclus volontairement.

L'application exige une approbation explicite, détecte les conflits d'identité, de contenu et de métadonnées, ne remplace pas un enregistrement local différent et permet de reprendre un lot après interruption. Les écritures sont atomiques par enregistrement, pas transactionnelles pour le lot entier.

## Écarts à fermer avant de déclarer la mémoire Android–Termux unifiée

1. **Vecteurs de compatibilité communs :** produire un petit corpus déterministe couvrant accents, caractères hors BMP, tags, limites de champs, chaînes vides autorisées et horodatages ; encoder côté Kotlin, décoder côté Python, puis l'inverse.
2. **Validation symétrique :** vérifier que les deux côtés rejettent exactement les mêmes enregistrements invalides, notamment les longueurs UTF-16, tags dupliqués, valeurs numériques et empreintes incohérentes.
3. **Adaptateur Android portable :** définir une frontière explicite entre le journal Keystore Android et les octets `.ormem`. L'export doit déchiffrer localement puis produire le format portable ; l'import doit vérifier le format et les conflits avant réécriture dans le journal Keystore. Ne jamais stocker les fichiers portables en clair comme remplacement du journal chiffré Android.
4. **Préservation sans perte :** garantir l'aller-retour exact de source vide, tags, catégorie, timestamps, importance, contenu et empreinte. Les faits historiques Android qui ne possèdent pas ces métadonnées doivent rester identifiés comme legacy ; ne pas inventer leur provenance.
5. **Politique de domaines et permissions :** conserver l'exclusion des domaines sensibles tant qu'une politique de consentement Android équivalente n'est pas définie. La synchronisation doit exiger une autorisation CORE explicite, une clé d'appareil approuvée et un consentement limité aux domaines.
6. **Conflits et reprise :** persister les conflits à examiner et l'état du lot dans une inbox durable ; vérifier la reprise après fermeture brutale entre deux écritures. Ne pas marquer un lot APPLIED avant la persistance durable de son état.
7. **Validation d'intégration :** ajouter tests unitaires Kotlin/JVM et Python sur les mêmes fixtures, puis tests instrumentés Android pour Keystore. Les tests bout-en-bout Android–Termux et sur Infinix restent une étape ultérieure, après stabilisation et autorisation.

## Décision d'architecture

Conserver le journal Android chiffré par Android Keystore et le dépôt Termux chiffré par son keyring comme autorités locales distinctes. Le format `.ormem` versionné est le format d'échange commun, pas une instruction d'utiliser un stockage partagé en clair. La synchronisation doit rester explicite, authentifiée, limitée aux domaines approuvés et sans écrasement silencieux.

## État de preuve

- Contrat CORE Kotlin présent : **confirmé par lecture du code**.
- Encodeur/décodeur portable Kotlin et Python présents : **confirmé par lecture du code**.
- Identité binaire des deux implémentations : **non prouvée par exécution de vecteurs croisés**.
- Journal Android Keystore directement compatible avec les fichiers `.ormem` : **non**.
- Synchronisation Android–Termux bout-en-bout : **non vérifiée**.
- Tests ou compilation de cette branche pendant cet audit : **non exécutés**.

## Suite de convergence — correction de normalisation

La comparaison détaillée du normaliseur a révélé une divergence réelle dans termux-runtime/orion_memory.py : l'expression régulière Python utilisait des antislashs doublés dans une chaîne raw. Elle ne traitait donc pas les tabulations et retours à la ligne comme les espaces, contrairement au normaliseur Kotlin (motif whitespace). Cela pouvait produire des empreintes et identifiants différents pour des contenus sémantiquement équivalents.

Correction intégrée : le motif Python reconnaît maintenant explicitement espace, tabulation, LF, VT, FF et CR.

Tests ajoutés :
- Python : deux enregistrements dont les champs ne diffèrent que par tabulations/retours à la ligne doivent avoir la même empreinte et le même ID.
- Kotlin CORE : même propriété via le coordinateur universel, avec tabulation et LF réels.

Cette correction réduit une divergence identifiée par lecture du code ; les tests restent ajoutés mais non exécutés. La compatibilité complète des octets du format portable reste à prouver par des vecteurs croisés, et le contrat de normalisation Unicode (notamment différences de casse Unicode entre runtimes) reste à examiner.
## Vecteur binaire partagé Kotlin/Python

Un vecteur déterministe version 1 a été ajouté dans orion-core/src/test/resources/portable-memory-v1-basic.hex. Il couvre les champs principaux, les horodatages, l'importance, deux tags dont un accentué, et une empreinte fixe.

Deux tests consomment le même fichier de référence :
- le test Python encode un MemoryRecord et vérifie l'égalité exacte des octets, puis décode le vecteur ;
- le test Kotlin écrit le MemoryRecord dans le dépôt portable, compare le fichier .ormem octet par octet au vecteur, puis relit l'enregistrement.

Le vecteur est partagé par les deux suites, mais les tests n'ont pas encore été exécutés. Il s'agit donc d'un garde-fou ajouté, pas encore d'une validation de compatibilité.
## Validation canonique des tags

L'audit des décodeurs a aussi mis en évidence une asymétrie : Python rejetait un fichier dont les tags n'étaient pas dans l'ordre canonique, tandis que Kotlin les triait silencieusement à la lecture. Le décodeur Kotlin exige maintenant que la séquence reçue soit déjà triée et sans doublons, comme Python. L'encodeur Kotlin et l'encodeur Python produisent déjà cet ordre canonique.

Cette correction et les tests du vecteur partagé restent à exécuter dans les environnements de test correspondants.
## Adaptateur Android Keystore — durcissement du contrat d'import

L'audit de AndroidEncryptedOrionMemoryRepository.kt a révélé trois pertes/incohérences à la frontière UniversalMemoryRepository :
- upsert remplaçait une provenance vide par la chaîne artificielle universal-memory ;
- les tags legacy réservés value étaient réexposés comme faux tags utilisateur legacy-value:..., ce qui modifiait l'ensemble de tags lors d'un aller-retour ;
- upsert validait surtout la présence et les tailles, sans vérifier l'empreinte SHA-256 et l'identifiant déterministe attendus du contrat CORE.

Corrections intégrées :
- préserver exactement source, y compris la chaîne vide ;
- ne plus injecter de pseudo-tag legacy-value dans les tags universels ; la valeur historique reste dans le fait Android chiffré, hors schéma MemoryRecord ;
- vérifier le format ID/empreinte, recalculer l'empreinte selon la normalisation CORE, vérifier l'ID lié au domaine, et appliquer les limites de longueur/tag du contrat portable ;
- refuser les tags utilisateur qui tenteraient d'usurper le préfixe réservé aux métadonnées internes.

Un test instrumenté Android couvre le round-trip source vide/tags et le rejet d'une empreinte falsifiée. Le test legacy existant a été ajusté pour vérifier que les tags utilisateur restent propres. Ces tests sont ajoutés mais non exécutés.

Limite toujours ouverte : aucun codec public Android d'import/export en octets n'est encore exposé. Le journal Android Keystore demeure le stockage durable et aucun fichier .ormem temporaire en clair ne doit être créé pour contourner cette frontière. La prochaine intégration doit extraire un codec portable commun dans ORION CORE ou créer un adaptateur mémoire-à-octets qui chiffre immédiatement toute donnée temporaire et vérifie les permissions avant import.
## Codec public et frontière Android ↔ Termux — intégration suivante

### Codec commun ORION CORE
- Nouveau `orion-core/.../PortableMemoryRecordCodec.kt` : `encode(MemoryRecord): ByteArray` et `decode(ByteArray): MemoryRecord`.
- Le codec reprend le format ORION-MEMORY v1 déjà utilisé par Python : magic, version, champs UTF-8 préfixés par longueur big-endian, tags triés, horodatages, importance, empreinte et SHA-256 final.
- Le checksum reste un contrôle de corruption, pas une authentification ni un chiffrement.
- `PortableFileUniversalMemoryRepository` délègue désormais son encodage/décodage à ce codec public au lieu de conserver une deuxième implémentation Kotlin.
- Le test existant du vecteur partagé Kotlin/Python passe désormais indirectement par le codec public ; un test round-trip/tampering du codec a été ajouté.

### Adaptateur Android Keystore
- `AndroidEncryptedOrionMemoryRepository.exportPortableRecords(domains)` exporte uniquement les faits explicitement marqués Universal CORE et limite l'export à KNOWLEDGE, DOCUMENT et TASK.
- Les faits legacy non classifiés sont exclus ; PERSONAL, CONVERSATION et SYSTEM sont exclus de cette première politique de synchronisation.
- `importPortableRecords(payloads, approvedDomains, explicitlyApproved)` exige l'approbation explicite, borne le lot à 64 éléments et 4 Mio, décode et valide tout le lot avant la première écriture, vérifie domaine, empreinte et ID déterministe, rejette les tags réservés et détecte les conflits d'ID/empreinte/métadonnées.
- Les données importées sont réécrites via le dépôt Android existant : l'autorité durable reste le journal chiffré Keystore, jamais un répertoire .ormem en clair.
- Si un échec de stockage survient pendant les écritures successives, le résultat distingue FAILED et PARTIAL_FAILURE ; la couche n'affirme pas une transaction atomique multi-enregistrement.
- Les tableaux d'octets exportés sont du plaintext transitoire en mémoire. L'appelant doit les placer immédiatement dans un transport chiffré et authentifié et ne jamais les enregistrer tels quels.

### Tests ajoutés
- `PortableFileUniversalMemoryRepositoryTest.publicCodecRoundTripsPortableRecordsAndRejectsTampering`.
- `AndroidEncryptedOrionUniversalMemoryIntegrationTest.portableCodecTransfersOnlyApprovedExplicitRecordsIntoKeystoreJournal` : approbation, transfert, relance idempotente et refus d'un domaine personnel.
- Tests ajoutés mais non exécutés ; aucune compilation Kotlin/Android ni exécution instrumentée n'a été faite.

### Limites de sécurité et travaux restants
- Le protocole Python `ORION-SYNC-WIRE` inspecté signe et protège contre le rejeu le contenu, mais son enveloppe transporte actuellement `payload_base64` en clair : signature ≠ confidentialité. Ne pas considérer la synchronisation réseau comme chiffrée de bout en bout.
- Le codec commun et l'adaptateur Android sont maintenant disponibles, mais le raccordement Android au protocole fédération/sync (signature Ed25519 via Keystore, vérification de pair, compteur anti-rejeu durable, consentement à durée limitée, accusé signé et journal de reprise) n'est pas encore branché.
- Il faut ajouter une couche de chiffrement de transport de bout en bout ou un chiffrement de lot avant signature, avec clés de chiffrement distinctes des clés de signature, rotation et tests d'interopérabilité. Ne pas réutiliser le secret Bearer du bridge comme clé de chiffrement.
- `OrionDataBackupManager` est une archive DATA chiffrée par passphrase pour sauvegarde/restauration ; il ne remplace pas le protocole de synchronisation incrémentale et ne doit pas être confondu avec lui.
### Échange portable chiffré hors ligne
- Ajout de `exportEncryptedPortableBundle()` et `importEncryptedPortableBundle()` dans `AndroidEncryptedOrionMemoryRepository`.
- L'export sérialise en mémoire une enveloppe bornée ORION-XFER1 puis la chiffre avec `OrionDataBackupCipher` (AES-256-GCM et dérivation PBKDF2-HMAC-SHA256 existante). Aucun fichier `.ormem` temporaire en clair n'est écrit.
- L'import vérifie d'abord l'approbation, authentifie/déchiffre l'enveloppe, vérifie magic/version/nombre/tailles/trailing bytes, puis délègue au même importateur qui contrôle domaines, empreintes, IDs et conflits avant écriture Keystore.
- Test instrumenté ajouté pour transfert chiffré, lecture depuis le journal destinataire et rejet d'une enveloppe altérée. Test non exécuté.
- Ce mécanisme est un échange portable chiffré par phrase secrète, pas encore la confidentialité réseau automatique : la phrase secrète doit être transmise hors bande par un canal sûr et effacée de la mémoire de l'appelant après usage.
- Les buffers plaintext du bundle et les tableaux d'octets `.ormem` sont remis à zéro (`fill(0)`) après chiffrement/déchiffrement/import, dans un bloc `finally` pour couvrir aussi les échecs. Les objets `String`/`MemoryRecord` nécessaires au traitement restent soumis au cycle de vie mémoire JVM.

## Synchronisation fédérée — chiffrement de transport et anti-rejeu durable

### Enveloppe AEAD commune Kotlin/Python
- Nouveau `termux-runtime/orion_sync_wire_aead.py` et `orion-core/.../OrionSyncWireCipher.kt` : enveloppe `ORION-SYNC-AEAD` version 1 en AES-256-GCM.
- Le contenu signé `ORION-SYNC-WIRE` est chiffré après signature. À réception, le code déchiffre d'abord puis vérifie la signature, le pair épinglé, le destinataire et la séquence via le protocole signé existant.
- Le header binaire contient version de format, version de clé, IDs émetteur/destinataire, session, séquence et nonce. Les métadonnées de routage sont visibles mais authentifiées comme AAD GCM : leur modification fait échouer l'authentification.
- Limite : les métadonnées de routage sont donc exposées au transport ; seuls le contenu signé et les enregistrements sont confidentiels.
- Les résolveurs de clés sont maintenant directionnels `(peer, key_version, sender, recipient)` afin que A→B et B→A utilisent des clés distinctes.
- `build_encrypted_signed_sync_message()` et `decrypt_and_verify_signed_sync_message()` raccordent l'AEAD au protocole de signature Python ; le garde anti-rejeu n'est appelé qu'après authentification AEAD et vérification de la signature.

### Dérivation de clés
- Nouveau `orion_sync_key_schedule.py` et `OrionSyncKeySchedule.kt` : HKDF-SHA256 dérive une clé AES-256 directionnelle depuis un secret ECDH authentifié fourni par l'adaptateur hôte.
- La dérivation lie les deux identités d'appareils, leurs IDs de clés de signature, la direction et la version de clé.
- Les clés de signature Ed25519, clés AEAD et Bearer du bridge sont des usages séparés ; aucune réutilisation n'est prévue.
- Un vecteur fixe HKDF est partagé par les tests Kotlin et Python. Un vecteur binaire AEAD fixe vérifie le format et le chiffrement AES-GCM identiques des deux côtés.
- Limite importante : la génération/stockage des clés ECDH et l'échange authentifié de leurs clés publiques ne sont pas encore implémentés. Le secret ECDH reste une dépendance injectée ; aucune clé de production n'est créée par ces modules.

### Anti-rejeu durable
- Nouveau `termux-runtime/orion_sync_replay.py` : `SQLiteReplayGuard` stocke atomiquement les plus hautes séquences par session, avec SQLite `WAL`, `synchronous=FULL`, fichier privé et capacité bornée à 4096 sessions. Les sessions ne sont pas évincées silencieusement ; un registre plein refuse les nouvelles sessions.
- `orion_sync_protocol.py` accepte désormais tout garde qui expose `accept`, ce qui permet d'utiliser le garde SQLite pour messages et accusés signés, au lieu du seul ReplayGuard mémoire.
- Nouveau contrat CORE `OrionReplaySequenceStore` et `OrionDurableReplayGuard` : l'adaptateur doit persister atomiquement la progression avant de confirmer l'acceptation.
- `AndroidKeystoreReplaySequenceStore.kt` implémente ce contrat avec AES-256-GCM, clé Android Keystore non exportable et écriture `AtomicFile`. Si le fichier chiffré disparaît alors que la clé Keystore existe, l'état ne repart pas de zéro : échec fermé.
- Test instrumenté Android ajouté pour persistance entre instances et absence de l'ID de session en clair dans le fichier.

### Tests ajoutés
- Python : `test_orion_sync_wire_aead.py`, `test_orion_sync_key_schedule.py`, `test_orion_sync_replay.py`.
- Kotlin : tests de vecteur HKDF, vecteur AEAD, séparation directionnelle et garde durable dans `FederationProtocolTest.kt`.
- Android : `AndroidKeystoreReplaySequenceStoreTest.kt`.
- Tests écrits mais non exécutés. Aucune compilation, aucun test JVM/instrumenté, aucun échange réseau réel et aucun test sur l'Infinix n'ont été lancés.

### État de la chaîne et limites restantes
- Les briques de chiffrement, dérivation directionnelle et anti-rejeu sont intégrées et raccordées dans le pipeline Python de construction/réception des messages signés.
- Le journal outbox Termux reste chiffré par son propre AEAD et keyring versionné ; il est distinct du chiffrement du transport.
- Android dispose du chiffrement wire et du stockage anti-rejeu Keystore, mais il manque encore un fournisseur de signature Ed25519 Android relié au Keystore, un fournisseur ECDH Android/Termux, un stockage durable des secrets de session par pair, ainsi que l'implémentation concrète de `OrionSecurePeerChannel` et du codec de signature Android.
- Le consentement durable par domaine, l'accusé de réception relié à la transition outbox ACKNOWLEDGED, la rotation/révocation des clés AEAD de pair et la reprise réseau bout en bout restent à raccorder.
- Ne pas activer le transport réseau tant que les adaptateurs de clés ECDH/AEAD et de signature ne sont pas présents et que les tests d'interopérabilité ne sont pas exécutés.
## Mise à jour — identité fédérée v2 et transport AEAD raccordé

Cette section remplace les limites provisoires précédentes sur l'absence de fournisseur ECDH et de signature Android. Les composants sont ajoutés, mais restent à compiler et tester.

### Identité Android
- `OrionFederatedDevice` prend en charge v1 et v2. V2 inclut la clé publique ECDH secp256r1 X.509.
- Les transcripts `ORION-PAIR-V2` et `ORION-PAIR-INIT-V2` signent les empreintes SHA-256 des deux clés ECDH ; une substitution de clé d'accord après pairing invalide les preuves.
- `AndroidKeystoreFederationKeyStore.kt` fournit deux paires distinctes P-256 : ECDSA pour signature et ECDH pour accord. Les signatures wire sont des `r||s` de 64 octets avec normalisation low-S.
- `AndroidOrionFederationIdentityService.kt` fournit un identifiant d'installation stable dans `noBackupFilesDir` et une façade différée pour identité, signature, vérification et dérivation.
- ECDH Android exige Android 12+ (API 31). Le fournisseur expose l'indicateur hardware-backed sans garantir qu'un appareil donné possède un élément matériel.

### Identité Termux
- `orion_sync_ecdsa.py` et `orion_sync_ecdh.py` fournissent la signature et l'accord P-256 interopérables avec Android.
- `orion_termux_federation_keystore.py` stocke des clés privées de signature et ECDH distinctes, chiffrées AES-256-GCM au repos. Le répertoire doit être 0700 et les fichiers 0600 ; propriétaire, liens symboliques, format et authenticité sont vérifiés.
- `TermuxFederationIdentityService` conserve l'identifiant d'appareil ; `TermuxFederationKeyProviderAdapter` expose la signature au contrat commun.
- Classification : stockage logiciel Termux, exportable en mémoire de processus. La clé AES et les clés chiffrées restent dans le même répertoire privé ; ce n'est pas équivalent à Android Keystore/StrongBox. La rotation exige un nouvel enrôlement approuvé et n'est pas automatisée.

### Persistance, transport et anti-rejeu
- `orion_trust_registry.py` authentifie maintenant la version de protocole et la clé ECDH publique dans le MAC de chaque identité. La migration v1 vérifie les anciens MAC, conserve les anciennes identités en v1 et s'exécute transactionnellement.
- `orion_sync_encrypted_https_handler.py` réalise le chemin v2 : résolution d'un pair exact autorisé `sync:write`, déchiffrement AES-GCM, vérification de la signature et du destinataire, staging dans l'inbox chiffrée, puis ACK signé et chiffré.
- `orion_sync_delivery.py` chiffre les messages sortants v2 et déchiffre les ACK avant leur validation. Les chemins JSON signés en clair restent réservés aux identités v1.
- `orion_sync_transport.py` accepte le type binaire `application/orion-sync-aead`. Le serveur mTLS exige TLS 1.2 minimum et une activation explicite.
- `OrionSyncTrustRuntime.create_encrypted_https_server()` compose le registre, le récepteur AEAD et le serveur HTTPS ; il construit le serveur sans le démarrer.
- `PeerScopedReplayGuard` sépare les compteurs par pair et session. Le runtime réseau Termux exige un `SQLiteReplayGuard` durable, y compris pour les ACK v2.

### Tests ajoutés
- Python : `test_orion_sync_ecdsa.py`, `test_orion_sync_ecdh.py`, `test_orion_termux_federation_keystore.py`, `test_orion_sync_encrypted_https_handler.py`, tests de livraison, runtime, registre et anti-rejeu enrichis.
- Android instrumenté : `AndroidKeystoreFederationKeyStoreTest.kt` et `AndroidKeystoreReplaySequenceStoreTest.kt`.
- Tous ces tests sont écrits mais non exécutés. Aucune compilation Kotlin/Android, aucun test Python sur checkout, aucune connexion mTLS réelle et aucun test Infinix.

### Limites restantes
- L'interface Android ne possède pas encore de magasin persistant `OrionPeerTrustStore` ni d'écran de vérification d'empreinte et d'approbation utilisateur.
- Le pont Android–Termux qui déléguerait signature et ECDH à un détenteur d'identité unique n'est pas réalisé ; les deux runtimes peuvent créer des identités v2 séparées.
- Le provisioning des certificats mTLS, la rotation/révocation coordonnée des clés et la persistance des sessions/versions de clé par pair restent à raccorder.
- Le coordinateur de livraison attend une façade runtime (`build_sync_wire_message`, `send_sync_wire_https`, `accept_sync_ack`). Son adaptateur de production vers le journal outbox et la configuration TLS n'est pas encore prouvé.
- Les données reçues restent en attente d'approbation ; aucun import automatique n'est effectué.

**État de preuve :** code ajouté et relu statiquement ; aucune preuve d'exécution n'est revendiquée.

## Complément — magasin de confiance Android et consentement par domaine

- Nouveau `AndroidKeystorePeerTrustStore.kt` : registre persistant chiffré AES-256-GCM avec clé non exportable Android Keystore et écriture `AtomicFile`. Les identités v1/v2, clés publiques, permissions et domaines sont authentifiés dans un seul état chiffré.
- Le registre échoue fermé si le fichier ou la clé Keystore manque de façon incohérente, rejette les liens symboliques sur le fichier et sa sauvegarde, refuse la réassociation d'un même device ID à un autre fingerprint et exige une révocation explicite avant remplacement.
- `pin()` ne donne aucun accès de synchronisation. Il est appelé par le protocole de pairing après le contrôle `explicitApproval`. Les permissions `sync:read` / `sync:write` et domaines KNOWLEDGE / DOCUMENT / TASK exigent une seconde approbation explicite via `grantSyncAccess()`. PERSONAL, CONVERSATION et SYSTEM restent exclus.
- `AndroidOrionFederationIdentityService` expose maintenant le magasin, la vérification de pairing et la délégation de consentement par domaine.
- Tests instrumentés ajoutés pour persistance chiffrée, non-divulgation du device ID dans le fichier, refus d'un fingerprint substitué, approbation explicite et séparation des domaines. Tests non exécutés.
- Limite : aucune interface utilisateur Android ne présente encore les fingerprints ni les contrôles d'approbation ; les méthodes sont prêtes dans le service, mais le parcours utilisateur doit être relié à l'interface avant activation.

## Complément — consentement par domaine Termux et liaison à l'approbation

- `EnrollmentChallenge.signed_payload()` inclut maintenant les permissions demandées, les domaines autorisés et la durée d'autorisation. L'approbation administrateur et la preuve de possession signent donc exactement le même ensemble de scopes ; une modification après signature fait échouer l'enrôlement.
- Le registre persiste `allowed_domains_json` dans le MAC des identités. Les domaines autorisés sont limités à KNOWLEDGE, DOCUMENT et TASK ; les anciens enregistrements migrent avec un ensemble vide, donc aucun droit de domaine n'est ajouté implicitement.
- `OrionAuthenticatedTrustRegistry.authorize(..., domain=...)` et `RegistryBackedSyncTrust.is_authorized()` contrôlent permission et domaine.
- Le récepteur AEAD vérifie chaque domaine du lot avant de persister le compteur anti-rejeu et avant de placer le lot dans l'inbox. Un lot refusé pour domaine non autorisé ne consomme pas la séquence.
- Tests ajoutés pour lier l'approbation aux scopes/TTL, vérifier l'autorisation par domaine et confirmer qu'un refus de domaine ne consomme pas la séquence. Tests non exécutés.

- Le récepteur historique v1 applique maintenant lui aussi le consentement par domaine avant de consommer la séquence anti-rejeu et avant le staging. Le runtime Termux exige un garde SQLite durable pour les serveurs v1 comme v2 ; les tests unitaires directs peuvent toujours injecter un garde mémoire.
