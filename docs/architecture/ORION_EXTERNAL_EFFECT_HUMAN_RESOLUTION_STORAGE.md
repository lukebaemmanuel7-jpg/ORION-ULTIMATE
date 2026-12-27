# Transaction de stockage pour la résolution humaine auditée

**Statut :** conception documentaire. Aucun code de transaction ni flux de résolution n'est activé.

## 1. Décision

La résolution humaine exige une atomicité indivisible entre :

1. la transition de l'entrée d'effet, lorsqu'une preuve technique l'autorise ;
2. l'ajout de l'événement d'audit append-only ;
3. la consommation de l'approbation à usage unique.

Ces trois opérations doivent être écrites dans **un seul snapshot chiffré**, sous le même verrou inter-processus et via un seul remplacement atomique. Deux fichiers séparés, même protégés chacun par `AtomicFile`, ne fournissent pas cette garantie.

Le stockage actuel ne doit pas être étendu par une séquence d'appels `compareAndSet` puis `appendAudit` (ou l'inverse). Il faut une nouvelle primitive transactionnelle, appelée exclusivement par le coordinateur CORE.

## 2. Modèle logique versionné

Le snapshot logique version 2 contiendra trois collections bornées :

### 2.1 Entrées d'effet

Les `OrionExternalEffectEntry` existantes, inchangées dans leur sens métier. Les invariants d'identité, de clé, de version, d'état, d'horodatage et de nombre de tentatives restent contrôlés avant chaque écriture.

### 2.2 Événements d'audit

Un événement immuable comprend au minimum :

- `eventSchemaVersion` et `eventId` ;
- `effectId`, digest de l'identité et `requestSha256` ;
- état/version observés et état/version résultants, si une transition a eu lieu ;
- décision structurée et code de motif borné ;
- référence de réviseur authentifié, jamais une identité libre fournie par l'interface ;
- digest de l'approbation consommée ;
- référence opaque et digest des preuves vérifiées ;
- résultat de vérification : `APPLIED`, `NOT_APPLIED`, `INDETERMINATE` ou `NOT_REQUIRED` ;
- horodatage, identifiant de transaction et digest de l'événement précédent.

Les événements sont append-only : aucune API de mise à jour ou suppression n'est exposée. Une correction produit un nouvel événement qui référence celui qu'elle rectifie.

### 2.3 Approbations consommées

Le snapshot conserve un registre borné de digests de nonce/approbation déjà consommés, associés à `eventId`, `effectId` et horodatage. Aucun jeton, secret ou preuve d'authentification réutilisable n'est conservé.

La réutilisation d'un nonce est un rejeu : elle ne crée pas un nouvel événement et ne déclenche aucune transition. Une répétition avec le même identifiant de transaction retourne le résultat déjà commité.

## 3. Primitive CORE proposée

Le contrat de stockage devrait exposer une opération conceptuelle unique, par exemple :

```kotlin
fun commitHumanResolution(
    expectedEffectId: String,
    expectedVersion: Long,
    expectedState: OrionExternalEffectState,
    replacement: OrionExternalEffectEntry?,
    auditEvent: OrionExternalEffectAuditEvent,
    approvalConsumption: OrionExternalEffectApprovalConsumption
): OrionExternalEffectTransactionResult
```

Cette signature est illustrative et ne doit pas être copiée comme implémentation avant validation du modèle final.

Le résultat doit distinguer au minimum :

- `COMMITTED` : snapshot complet écrit et synchronisé ;
- `ALREADY_COMMITTED` : même transaction déjà appliquée ;
- `STALE_EFFECT` : version ou état attendu différent ;
- `APPROVAL_REPLAYED` : nonce déjà consommé pour une autre transaction ;
- `IDENTITY_CONFLICT` : l'événement ne correspond pas exactement à l'effet ;
- `LIMIT_REACHED` : capacité d'audit ou de nonce atteinte ;
- `INVALID_TRANSACTION` : invariant ou liaison de preuve invalide ;
- `STORE_ERROR` : écriture, chiffrement ou synchronisation échoués.

La primitive n'accepte pas une décision libre. Le coordinateur CORE construit le remplacement autorisé à partir d'une preuve vérifiée. Pour une décision de maintien du blocage, `replacement` est absent : seul l'événement de revue et la consommation de l'approbation sont ajoutés.

## 4. Séquence atomique du stockage Android

Sous le verrou de processus et le verrou OS déjà utilisés par le magasin :

1. rejeter les chemins symboliques et vérifier l'état du fichier ;
2. charger et authentifier le snapshot courant ;
3. valider la version du snapshot et toutes les entrées ;
4. rechercher `transactionId` et le digest du nonce pour détecter les répétitions ;
5. vérifier l'identité, l'état et la version de l'effet ;
6. vérifier que le nonce n'a pas été consommé ;
7. vérifier que l'événement référence exactement l'effet, la requête, la preuve et l'approbation ;
8. vérifier les invariants de transition et les limites de capacité ;
9. construire en mémoire le snapshot complet suivant ;
10. sérialiser, chiffrer avec AES-GCM et des données associées liées à la version du format ;
11. écrire le snapshot via `AtomicFile`, synchroniser le fichier, puis finaliser le remplacement ;
12. retourner `COMMITTED` uniquement après réussite de la finalisation.

Aucune collection en mémoire ne devient la source de vérité avant la réussite de l'écriture. Toute erreur avant le commit laisse le snapshot précédent intact ; toute erreur dont l'issue est incertaine est résolue par relecture du snapshot et recherche du `transactionId`, jamais par répétition aveugle.

L'événement d'audit, la nouvelle entrée d'effet et le nonce consommé font partie du même octet logique chiffré. Il n'existe donc aucun état durable où l'un serait présent sans les deux autres.

## 5. Versionnement et migration du format

Le format historique est `FORMAT_VERSION = 1`. Le magasin Android contient
désormais au niveau source un lecteur multi-format v1/v2 et un migrateur v1→v2 :

- magic v1, AAD v1 et alias Keystore historique conservés à l'identique ;
- reconnaissance exacte du magic v1 ou v2, puis un seul chemin de déchiffrement ;
- format inconnu, enveloppe tronquée, tag invalide, clé manquante ou payload
  invalide : échec fermé et récupération requise, sans fallback v2→v1 ;
- lecture v1 déchiffrée et décodée strictement, puis migration pure en mémoire
  vers génération 0, sans événement historique fictif ;
- lecture seule sans réécriture ni migration durable ;
- première mutation réelle : application de la mutation au snapshot migré,
  génération incrémentée, encodage v2 borné, chiffrement AES-GCM avec magic v2
  en AAD, vérification par déchiffrement/décodage en mémoire, puis une seule
  publication AtomicFile ;
- insertion identique déjà existante : aucun changement de génération et
  aucune migration durable ;
- clé historique jamais régénérée lorsqu'un fichier existe ou est attendu.

Le snapshot v2 porte une génération monotone. Le chiffrement authentifie le
magic v2 comme donnée associée. Les tailles et nombres d'entrées restent
strictement bornés avant allocation. La migration conserve les entrées v1 au
niveau sémantique ; l'archivage ou la purge ne fait pas partie de cette étape.

**État :** lecteur et migrateur présents au niveau source, mais non compilés,
non testés et non validés sur appareil. Leur fonctionnement runtime reste
non confirmé.


## 6. Chaînage et limites de l'audit

Chaque événement référence le digest du précédent et est lui-même haché sur une représentation canonique versionnée. Le snapshot stocke le digest terminal attendu. Au chargement, CORE vérifie l'ordre, l'unicité des identifiants, les liens et le digest terminal.

Ce chaînage détecte les incohérences et suppressions accidentelles dans le snapshot ; il ne rend pas le stockage inviolable face à un attaquant capable de remplacer simultanément le snapshot et toutes ses références. La protection au repos repose sur AES-GCM et Android Keystore. Une preuve d'audit distante ou matériellement attestée serait un chantier distinct.

## 7. Approbation et fenêtre de révocation

La vérification d'identité, des permissions et de la révocation relève du host/CORE, pas du magasin. Le host délivre une assertion de courte durée, à usage unique, liée au digest canonique du dossier de résolution. Le coordinateur vérifie cette assertion juste avant la transaction ; le magasin consomme atomiquement son nonce avec l'événement et la transition.

La garantie doit être formulée précisément : une révocation observée avant l'émission ou la validation de l'assertion bloque la transaction. Une révocation externe concurrente après cette validation ne peut pas être rendue atomique avec un fichier local sans protocole distribué avec l'autorité d'approbation. Cette fenêtre doit être réduite par une durée de vie très courte, un nonce unique et une revalidation immédiate. Si la politique exige une révocation instantanée linéarisable, l'autorité d'approbation doit participer elle-même à une transaction ou fournir un bail révocable vérifiable au commit.

En cas d'indisponibilité du service d'autorisation, de révocation ou d'horloge fiable, refus fermé.

## 8. Limites, capacité et rétention

Les limites doivent être configurées et testées avant activation :

- nombre maximal d'entrées d'effet ;
- nombre maximal d'événements d'audit ;
- taille maximale par événement et par preuve référencée ;
- nombre maximal de nonces consommés ;
- taille maximale totale du snapshot ;
- politique de rétention et archivage vérifiable.

Le magasin ne doit jamais supprimer silencieusement les événements les plus anciens pour libérer de la place. À capacité atteinte, la transaction échoue avec `LIMIT_REACHED` et l'effet reste bloqué. L'archivage éventuel doit être une opération distincte, vérifiable, avec preuve de réception durable avant toute purge locale.

## 9. Reprise et concurrence

- Deux transactions concurrentes sur la même version : une seule peut réussir.
- Deux transactions différentes réutilisant le même nonce : une seule peut réussir.
- Répétition du même `transactionId` et du même digest : retourner `ALREADY_COMMITTED`.
- Même `transactionId` avec contenu différent : conflit dur.
- Crash avant finalisation : relire le snapshot et déterminer si le commit est présent.
- Crash après finalisation mais avant réponse au demandeur : la répétition retrouve le commit et ne duplique rien.
- Corruption, clé manquante ou snapshot absent alors que la clé existe : récupération requise, aucune réinitialisation automatique.

Le verrou de fichier reste la frontière de sérialisation entre processus. `@Synchronized` sur le coordinateur seul ne suffit pas.

## 10. Ordre d'implémentation ultérieur

1. Finaliser les types CORE versionnés d'événement, d'approbation consommée et de résultat transactionnel.
2. Définir les limites de capacité et la politique de rétention.
3. Ajouter le codec v2 et le lecteur/migrateur v1 sans modifier le comportement du journal.
4. Ajouter la primitive transactionnelle au store Android.
5. Ajouter le coordinateur CORE qui valide preuves et approbations puis appelle une seule transaction.
6. Relier le superviseur à l'historique en lecture seule.
7. Préparer des tests ciblés de migration, concurrence, rejeu, corruption, crash et récupération.
8. Seulement après validation dédiée, envisager une interface de revue ; aucun provider n'est activé par cette brique.

## 11. État

Le lecteur multi-format v1/v2 et la migration v1→v2 sont présents au niveau
source dans le magasin Android. Ils ne rendent pas encore disponible la
transaction audit + consommation d'approbation + CAS, qui n'existe pas encore.
Aucun mécanisme de résolution humaine ne doit être présenté comme disponible
avant son implémentation et sa validation. L'intégration du stockage v2 n'a pas
été compilée, testée ni validée sur appareil ; son comportement runtime reste
non confirmé.


## 12. Contrats CORE versionnés — première brique source

Le fichier `OrionExternalEffectHumanResolutionModels.kt` introduit les modèles
CORE versionnés, sans modifier le magasin Android ni le journal v1 :

- `OrionExternalEffectAuditEvent` : événement immuable lié à l'effet exact,
  à l'état/version observés, à la décision, au réviseur authentifié, aux
  empreintes d'approbation et de preuve, au résultat de vérification, à la
  transaction et au digest précédent. Son digest est calculé sur un encodage
  UTF-8 length-prefixed versionné. La validation lie aussi l'événement à
  `OrionExternalEffectIdentity`.
- `OrionExternalEffectHumanDecision` et
  `OrionExternalEffectVerificationResult` : vocabulaires fermés. Une
  disposition humaine ne constitue pas une preuve ; seuls les résultats
  vérifiés `APPLIED` ou `NOT_APPLIED` peuvent accompagner une transition
  compatible.
- `OrionExternalEffectApprovalConsumption` : marqueur borné contenant
  uniquement les digests du nonce et de l'approbation, ainsi que les références
  de liaison. `matches(event)` vérifie leur cohérence avant stockage.
- `OrionExternalEffectTransactionStatus` et
  `OrionExternalEffectTransactionResult` : résultats explicites de la future
  primitive atomique. Un résultat positif doit identifier transaction,
  événement et génération ; un résultat négatif ne peut pas porter de
  métadonnées de succès.

Les identifiants, codes, digests et horodatages sont validés avec des bornes
strictes. Les modèles ne contiennent ni nonce brut, ni secret, ni payload de
preuve. Les événements restent des objets immuables au niveau du contrat ;
l'append-only et l'unicité du nonce devront être garantis par le futur magasin
transactionnel.

**Limite :** ces types sont présents au niveau source mais ne sont pas encore
connectés à un codec, à un stockage, à un coordinateur ou à une interface.
Ils ne rendent donc pas la résolution humaine disponible et ne modifient pas
le comportement d'exécution existant. Aucun test, build ou validation appareil
n'a été exécuté dans cette étape.


## 13. Capacités, admission et rétention — politique v2 proposée

Cette politique fixe des plafonds initiaux pour le premier stockage v2 Android.
Ce sont des limites de conception, pas des paramètres déjà appliqués au magasin
v1. Elles devront être représentées par une configuration immuable et validées
par le codec avant toute activation.

### 13.1 Plafonds durs

| Ressource | Plafond initial v2 | Règle |
|---|---:|---|
| Entrées d'effet Android | 4 096 | Inclut les effets actifs et les tombstones d'archive |
| Événements d'audit | 2 048 | Append-only, aucune éviction |
| Digests d'approbation/nonce consommés | 4 096 | Conservation permanente du marqueur anti-rejeu |
| Événements par effet | 64 | Le plafond global s'applique aussi |
| Taille sérialisée d'un événement | 1 536 octets | Références et codes seulement, jamais de preuve brute |
| Taille sérialisée d'une consommation | 512 octets | Digests et références bornées seulement |
| Snapshot clair complet | 8 Mio | Limite absolue, héritée de la borne actuelle Android |
| Marge réservée | 512 Kio | Réservée aux métadonnées de format, index et évolutions compatibles |

Le plafond de 65 536 entrées exposé par le contrat CORE générique n'est pas
retenu pour le premier magasin Android v2 : le budget de 8 Mio et les nouvelles
collections imposent une limite Android spécifique de 4 096. Le magasin doit
vérifier simultanément les plafonds de comptage **et** la taille exacte du
snapshot sérialisé. Les plafonds par collection ne garantissent pas qu'une
combinaison maximale de toutes les collections tienne dans 8 Mio.

L'admission est refusée si le prochain snapshot dépasserait 7,5 Mio
(8 Mio moins 512 Kio de réserve), même si chaque compteur reste sous son
plafond. Le codec doit calculer la taille avant allocation finale et avant
chiffrement ; aucun dépassement ne doit être découvert après mutation durable.

### 13.2 Réaction à la capacité atteinte

Toute limite atteinte retourne `LIMIT_REACHED` de façon explicite et sans
écriture partielle. Les effets demeurent dans leur état durable précédent.
En particulier :

- aucun effet `UNKNOWN_REQUIRES_RECONCILIATION` n'est débloqué ;
- aucune approbation n'est consommée si l'événement et la transition ne peuvent
  pas être engagés dans la même transaction ;
- aucun événement existant ni digest de nonce n'est écrasé ;
- aucune réduction automatique de rétention, rotation destructive ou
  suppression du plus ancien élément n'est autorisée ;
- le superviseur devra exposer la saturation et distinguer le manque de place
  d'une panne de stockage.

À l'approche de 75 % du plafond d'une collection ou du budget de taille, le
superviseur peut signaler une maintenance préventive. Cet avertissement ne
déclenche jamais une purge ni un archivage implicite. À 100 %, les opérations
qui exigent une nouvelle écriture auditée échouent fermées.

### 13.3 Rétention par catégorie

- **Effets actifs** (`PREPARED`, `DISPATCHING`,
  `UNKNOWN_REQUIRES_RECONCILIATION`, `RETRYABLE_FAILURE`) : conservation
  locale obligatoire. Aucun archivage ne peut les retirer du chemin de
  récupération.
- **Effets terminaux** (`SUCCEEDED`, `TERMINAL_FAILURE`, `CANCELLED`) :
  conservation locale par défaut. Un archivage futur peut déplacer leurs
  métadonnées détaillées uniquement après confirmation vérifiée de la copie
  durable ; un tombstone local doit préserver l'`effectId`, le digest
  d'identité/requête, l'état final, la version, les références/reçus hachés et
  le digest du manifeste d'archive. Le tombstone continue à bloquer la
  réutilisation conflictuelle de l'identifiant.
- **Événements d'audit** : aucune expiration temporelle automatique. Un
  archivage futur doit préserver l'ordre, les identifiants, le chaînage et un
  checkpoint local vérifiable. Une correction ajoute un nouvel événement ;
  elle ne réécrit jamais l'ancien.
- **Nonces consommés** : conservation permanente du digest anti-rejeu dans le
  magasin local. L'archivage des événements ne suffit pas à autoriser la
  suppression du digest de nonce. Tant qu'une structure de rejeu vérifiable,
  consultable hors ligne et sans faux négatif n'est pas spécifiée, aucun digest
  consommé ne peut être purgé.
- **Preuves** : aucun contenu brut dans le snapshot. Les pièces restent dans
  un stockage de preuve distinct, chiffré et soumis à sa propre politique de
  conservation ; le journal conserve uniquement référence opaque et digest.
  Une preuve encore nécessaire à une entrée non terminale ne peut pas être
  supprimée.

Aucune durée arbitraire (30, 90 ou 365 jours) ne remplace ces règles d'état et
de preuve. Une politique réglementaire ou produit pourra imposer une durée
supérieure, jamais une suppression qui détruit la capacité de détecter un
rejeu ou de reconstruire une décision.

### 13.4 Contrat minimal d'archivage ultérieur

L'archivage n'est pas implémenté par cette politique. Avant toute purge
détaillée future, il faudra un port séparé qui fournisse :

1. export canonique versionné et chiffré, avec comptage et digest de contenu ;
2. réception durable de l'archive par une destination autorisée ;
3. relecture ou vérification indépendante de l'archive et de son digest ;
4. manifeste de couverture indiquant les identifiants et plages de chaîne
   effectivement archivés ;
5. commit local atomique du checkpoint, du tombstone et de l'état d'archivage ;
6. récupération idempotente après interruption entre réception distante et
   commit local.

Un simple succès HTTP, un chemin de fichier, une réponse d'upload ou un
accusé non vérifié ne constitue pas une preuve de conservation durable.
L'archive ne doit pas être la seule protection contre le rejeu : les digests
de nonce consommés restent consultables localement. Si le stockage d'archive
est indisponible ou si sa preuve est incomplète, aucune purge n'a lieu.

### 13.5 Dimensionnement et comportement en surcharge

Les nombres ci-dessus sont des plafonds de sécurité initiaux, pas une promesse
de volume d'usage. La taille réelle dépend des longueurs des références et des
métadonnées. Le contrôle de taille du snapshot est donc l'autorité finale.
Le codec doit refuser les collections excessives avant de créer des tableaux
ou buffers proportionnels à des valeurs non validées.

Un snapshot proche de sa limite doit rester lisible et récupérable ; le système
ne doit pas tenter de « réparer » une saturation en supprimant des entrées.
La procédure de maintenance devra être explicite, auditable et distincte du
dispatch ou de la résolution humaine.

### 13.6 État de cette politique

Ces plafonds et règles sont une spécification pour le futur format v2. Ils ne
changent ni `FORMAT_VERSION = 1`, ni `DEFAULT_CAPACITY = 4096`, ni les
comportements actuels du magasin Android. Aucun compteur d'audit, registre de
nonce, mécanisme d'archivage ou alerte de saturation n'est encore branché.


## 14. Spécification du codec et de la migration v1 → v2

Le contrat détaillé du payload binaire v2, de l'enveloppe AES-GCM, du
décodage strict, du migrateur pur et de la première écriture atomique est
défini dans
`ORION_EXTERNAL_EFFECT_SNAPSHOT_V2_CODEC_MIGRATION.md`.

Décisions clés : magic v2 distinct utilisé comme AAD ; maintien de l'alias
Keystore historique pour lire v1 ; migration pure vers une génération 0 avec
collections audit/nonce vides ; première mutation et migration regroupées dans
un seul commit AtomicFile ; aucune migration lors d'une lecture seule ; aucun
fallback v2→v1 ; aucun choix de snapshot sur sa seule taille ; aucune
régénération de clé après perte.

**État :** spécification seulement. Le code actuel lit et écrit toujours le
format v1. Aucun lecteur multi-format, codec v2 ou migrateur n'a été ajouté.


## 15. Codec CORE v2 — première implémentation source

Le fichier `OrionExternalEffectSnapshotV2.kt` apporte désormais le modèle
logique v2, le codec binaire déterministe borné et la fonction pure
`migrateV1`. Les collections et les tailles sont bornées avant allocation ;
les champs texte sont décodés en UTF-8 strict ; les marqueurs nullable, enums,
tailles d'enregistrements et données terminales sont contrôlés. Les événements
et consommations sont sérialisés avec un préfixe de longueur inclus dans leur
budget maximal.

Le validateur lie les événements à l'identité d'effet conservée, vérifie le
chaînage d'audit global, les limites par effet, l'unicité des IDs et digests de
nonce, ainsi que le lien consommation/événement.

**Limite :** ce codec CORE n'est pas encore appelé par
`AndroidKeystoreExternalEffectJournalStore`. Il n'effectue aucun chiffrement,
ne lit aucun fichier et ne publie aucune migration. Aucun test ou build n'a été
exécuté.
