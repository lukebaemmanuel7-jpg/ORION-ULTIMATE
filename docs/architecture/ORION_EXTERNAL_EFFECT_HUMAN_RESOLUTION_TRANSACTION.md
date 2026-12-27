# Transaction atomique de résolution humaine des effets externes

**Statut :** contrat d'architecture préparatoire. Aucune transaction de résolution humaine n'est encore implémentée ou activée. Aucun réviseur, service d'approbation ou vérificateur de preuve n'est connecté.

## 1. Lacune confirmée

Le stockage v2 sait déjà sérialiser un snapshot contenant :
- les entrées d'effets ;
- les événements d'audit ;
- les consommations d'approbation.

Mais l'interface `OrionExternalEffectJournalStore` expose uniquement `loadAll`,
`get`, `insertIfAbsent` et `compareAndSet`. Ces méthodes ne peuvent pas
engager atomiquement un événement, un nonce consommé et une transition d'effet.
Il est interdit de composer plusieurs appels existants pour simuler cette
transaction.

Les modèles `OrionExternalEffectAuditEvent`,
`OrionExternalEffectApprovalConsumption` et
`OrionExternalEffectTransactionResult` sont des données, pas une preuve
d'authentification ni une autorisation de transition. Un client ne doit jamais
pouvoir choisir lui-même `verificationResult`, `reviewerRef` ou le résultat
d'état et faire traiter ces champs comme fiables.

## 2. Frontière de confiance requise

La future chaîne CORE doit séparer trois validations :

1. **Authentification et approbation host** : identité du réviseur, rôle,
   permissions actuelles, expiration, révocation, nonce et approbation
   action-bound courte durée.
2. **Vérification technique de preuve** : un vérificateur de preuve digne de
   confiance établit `APPLIED`, `NOT_APPLIED` ou `INDETERMINATE` à partir
   d'une source/provider authentifié. Une déclaration ou un choix UI n'est
   jamais cette preuve.
3. **Engagement atomique** : le magasin revalide sous verrou l'identité exacte,
   l'état/version observés, la chaîne d'audit, l'unicité du nonce et les limites,
   puis publie un seul snapshot v2.

Le vérificateur d'approbation et le vérificateur de preuve doivent refuser par
défaut. En l'absence de ces ports, aucun événement de résolution ne doit être
engagé. Le magasin ne doit pas considérer un simple booléen provenant de l'UI
comme une preuve d'autorisation.

## 3. Contrat de transaction CORE

La future requête immuable doit contenir :

- identité complète de l'effet (taskId, effectId, providerId, operationId,
  requestSha256) ;
- état attendu `UNKNOWN_REQUIRES_RECONCILIATION` et version attendue ;
- événement d'audit complet, incluant eventId, transactionId, décision,
  reviewerRef authentifié, approvalDigest, provenance et résultat du
  vérificateur de preuve ;
- consommation contenant uniquement nonceDigest, approvalDigest, eventId,
  effectId, transactionId et timestamp ;
- remplacement d'effet facultatif, présent uniquement si une preuve vérifiée
  autorise une transition ;
- preuve d'approbation host opaque, courte durée et liée à l'empreinte exacte
  de tous les champs précédents.

Aucun nonce brut, jeton, secret, payload fournisseur, reçu brut ou pièce de
preuve brute ne doit entrer dans le snapshot.

La transaction doit être refusée si les données ne sont pas cohérentes entre
elles : identité et empreinte de requête, eventId, transactionId,
approvalDigest, nonceDigest, timestamp, état/version observés, état/version
résultants et références de preuve.

## 4. Primitive atomique du magasin

Ajouter une primitive dédiée, distincte de `compareAndSet`, qui reçoit un
objet transaction validé par CORE et effectue sous le verrou process + OS :

1. lire et authentifier le snapshot courant ;
2. détecter une répétition exacte d'une transaction déjà engagée ;
3. vérifier l'identité de l'effet et son état/version attendus ;
4. vérifier que le dernier événement référencé par
   `previousEventDigest` est exactement le dernier digest durable ;
5. refuser eventId, transactionId ou nonceDigest déjà consommés, sauf répétition
   strictement identique de la transaction complète ;
6. vérifier les plafonds d'événements, de nonces, d'événements par effet et la
   taille réelle du snapshot ;
7. ajouter l'événement append-only et la consommation du nonce ;
8. appliquer, le cas échéant, le remplacement d'effet autorisé ;
9. incrémenter la génération une seule fois ;
10. encoder, chiffrer, relire/déchiffrer et décoder le candidat v2 ;
11. publier le candidat avec un seul `AtomicFile` replacement.

Aucune écriture intermédiaire n'est permise. Si une étape échoue avant
publication, l'ancien snapshot reste la référence. Si l'issue de publication
est incertaine, le résultat doit être résolu par relecture du journal ; ne
jamais refaire aveuglément une décision ou consommer un nouveau nonce.

La primitive doit renvoyer un résultat explicite, sans métadonnées de succès
pour les statuts négatifs.

## 5. Idempotence et concurrence

- Une répétition avec le même eventId, transactionId, nonceDigest et contenu
  intégralement identique retourne `ALREADY_COMMITTED` avec la génération déjà
  enregistrée.
- Même eventId ou transactionId avec un contenu différent : conflit, jamais
  écrasement.
- Nonce déjà consommé par une autre transaction : `APPROVAL_REPLAYED`.
- Version/état de l'effet périmés : `STALE_EFFECT`; aucune réapplication sur la
  version courante.
- Deux décisions concurrentes sur la même version : une seule peut être
  publiée sous le verrou.
- Le chaînage append-only est global et ordonné par l'ordre réel d'engagement,
  pas par l'horodatage fourni par le client.
- Les horodatages doivent être strictement monotones dans la chaîne ; les
  événements ne sont jamais réordonnés après publication.

## 6. Matrice des dispositions

| Décision / preuve vérifiée | Événement | Transition |
|---|---|---|
| Demander réconciliation | Append + nonce consommé | Aucune |
| Maintenir blocage / escalader | Append + nonce consommé | Aucune |
| Signaler divergence | Append + nonce consommé | Aucune |
| Preuve Applied | Append + nonce consommé | Vers SUCCEEDED seulement avec reçu vérifié |
| Preuve NotApplied | Append + nonce consommé | Vers RETRYABLE_FAILURE ou TERMINAL_FAILURE selon la politique CORE |
| Preuve absente/indéterminée | Append + nonce consommé si revue autorisée | Aucune |

Les transitions d'état ne sont pas déterminées par un champ libre de l'événement.
Le CORE construit le remplacement à partir du résultat du vérificateur de preuve,
des limites de tentatives et de l'entrée courante. La revue humaine n'invente
pas une preuve et ne crée aucune transition `CANCELLED`.

## 7. Limites et rétention

Appliquer les limites déjà retenues pour le snapshot Android v2 :

- 4 096 entrées d'effet ;
- 2 048 événements d'audit ;
- 4 096 consommations de nonce ;
- 64 événements par effet ;
- 1 536 octets sérialisés par événement, préfixe inclus ;
- 512 octets par consommation, préfixe inclus ;
- 8 Mio de snapshot clair, admission à 7,5 Mio.

Aucune purge automatique. Les nonces consommés et les événements d'audit ne
sont pas supprimés pour libérer de la place. À saturation, refuser la transaction
entièrement avec `LIMIT_REACHED`, sans transition partielle.

## 8. Migration et récupération

Les snapshots v1 migrés en mémoire ont une génération 0 et des collections
d'audit/nonce vides. La première transaction humaine sur un snapshot v1 doit
publier migration, événement, consommation et éventuelle transition dans une
seule écriture v2. Il ne faut pas migrer d'abord puis tenter une seconde écriture
transactionnelle.

La lecture seule ne migre pas. Une transaction invalide, une approbation
refusée, une preuve indéterminée, une collision, un nonce rejoué, un dépassement
de capacité ou un état périmé ne doivent pas déclencher d'écriture.

## 9. Résultats minimaux

Les résultats existants couvrent déjà
`COMMITTED`, `ALREADY_COMMITTED`, `STALE_EFFECT`,
`APPROVAL_REPLAYED`, `IDENTITY_CONFLICT`, `LIMIT_REACHED`,
`INVALID_TRANSACTION` et `STORE_ERROR`. Il faut ajouter un résultat explicite
pour refus d'autorisation et, si nécessaire, distinguer conflit d'événement,
conflit de transaction et refus de preuve. Les résultats positifs seuls portent
transactionId, eventId et snapshotGeneration.

## 10. Conditions avant activation

Aucune UI ni route d'action ne doit appeler la primitive avant que soient
implémentés et examinés :

- le vérificateur d'approbation host avec refus par défaut ;
- le vérificateur de preuve provider avec provenance et liaison à la requête ;
- le constructeur CORE du dossier canonique et du digest d'événement ;
- la primitive transactionnelle Android, sous verrou et AtomicFile unique ;
- la reprise idempotente après interruption et la distinction entre résultat
  négatif certain et publication d'issue incertaine ;
- les tests dédiés de concurrence, rejeu, expiration, révocation, intégrité du
  chaînage, interruption et saturation.

**État actuel :** contrat préparatoire seulement. Aucun flux humain n'est
opérationnel, aucun fournisseur n'est connecté et aucune validation par tests,
build ou appareil n'a été effectuée.
