# ORION — journal durable des effets externes

**Statut :** décision d'architecture proposée pour intégration progressive  
**Périmètre :** CORE commun, providers Android/PC/Termux et gateways externes  
**Principe :** aucune opération externe non idempotente ne peut être rejouée sur la seule base d'un bail de tâche expiré.

## 1. Constat sur l'existant

L'audit du runtime sur cette branche distingue plusieurs mécanismes complémentaires, mais aucun ne constitue encore un journal générique des effets externes :

- `OrionCapabilityAuditSink` enregistre `STARTED`, `FINISHED` et `REJECTED`, avec empreinte des arguments. Le registre bloque l'action si l'écriture préalable échoue. En revanche, ces événements ne portent pas d'identifiant d'effet stable, ne constituent pas une machine à états récupérable et ne permettent pas à eux seuls de savoir si le système distant a exécuté une action après une interruption.
- `OrionSyncJournal` et `OrionSyncOutbox` gèrent le transport de lots de synchronisation : enveloppes immuables, digest, accusé de réception vérifié et reprise. Leur domaine est le transfert inter-appareils, pas les actions arbitraires d'un provider.
- `OrionFederationRevocationOutbox` gère spécifiquement la livraison d'événements de révocation signés et leurs accusés de réception.
- `OrionAgentTaskStore` récupère les tâches dont le bail `RUNNING` est périmé. Cette reprise est « au moins une fois » : elle ne prouve pas qu'un effet externe commencé avant l'interruption n'a pas déjà été appliqué.
- `OrionAutomationEngine` délègue l'exécution à un adaptateur typé après les contrôles de capacité. Il ne possède pas de journal d'effets durable.
- `OrionGitHubToolGateway` journalise les appels et transmet déjà une clé à `replaceFileAndCommit`, mais cette clé est actuellement dérivée du run et du chemin. Les opérations de création de branche et d'ouverture de pull request ne reçoivent pas de clé uniforme ni de contrat de réconciliation.

Ces systèmes doivent être réutilisés dans leurs domaines respectifs, pas remplacés ni fusionnés artificiellement.

## 2. Décision d'architecture

Ajouter au CORE un contrat indépendant, nommé conceptuellement **External Effect Journal**, qui devient le passage obligatoire entre une capacité autorisée et tout provider susceptible de produire un effet externe.

Le journal est un registre d'intentions et de résultats, pas un moteur réseau et pas un détenteur de secrets. Il ne choisit pas le provider, n'accorde pas les permissions et ne transforme pas une réponse de modèle en autorisation.

Le chemin d'exécution visé est :

1. CORE valide la capacité, les arguments, les permissions et l'approbation humaine requise.
2. CORE construit une identité d'effet stable et une empreinte canonique de la requête.
3. Le journal insère durablement l'intention avant tout appel externe.
4. Le dispatcher réclame cette intention par transition atomique vers `DISPATCHING`.
5. Le provider reçoit la clé d'idempotence et le contexte minimal nécessaire.
6. Le résultat ou le reçu distant est enregistré durablement avant de déclarer l'action terminée.
7. En cas de reprise, CORE consulte le journal et le provider pour réconcilier l'effet ; il ne répète pas aveuglément une opération dont le résultat est incertain.

Le journal ne doit pas être implémenté dans le Worker des agents, dans l'interface utilisateur, ni dans un provider isolé. Il doit rester une primitive CORE réutilisable par les gateways et adaptateurs typés.

## 3. Identité stable et clé d'idempotence

Chaque effet possède :

- `effectId` : identifiant logique stable fourni par le plan d'exécution, conservé lors des reprises ;
- `taskId` : tâche ou mission à l'origine de l'effet ;
- `providerId` : espace de noms stable du système externe ;
- `operationId` : opération typée et versionnée ;
- `requestSha256` : empreinte de la représentation canonique des paramètres utiles à l'effet ;
- `idempotencyKey` : clé stable, opaque et déterministe.

La clé est dérivée d'un encodage canonique versionné de `taskId`, `effectId`, `providerId`, `operationId` et `requestSha256`, avec séparation non ambiguë des champs, puis hachée. Elle ne doit contenir ni jeton, ni mot de passe, ni contenu d'authentification. Un HMAC peut être préféré si le contexte de menace rend souhaitable une clé non prédictible ; son secret reste dans le host et ne sort jamais du stockage protégé.

Règles impératives :

- La même intention logique réutilise exactement la même clé après redémarrage, retry ou changement de Worker.
- Le même couple `taskId + effectId` associé à une empreinte différente est un conflit ; CORE ne crée pas silencieusement un nouvel effet.
- Une nouvelle action volontaire, même si ses paramètres ressemblent à une action passée, reçoit un nouvel `effectId`.
- Les paramètres canoniques doivent être construits par le code typé, jamais par concaténation ambiguë ni par sérialisation instable.
- Les secrets et données personnelles inutiles ne sont ni copiés dans le journal, ni inclus dans les messages d'erreur.

## 4. Enregistrement durable

Schéma logique minimal d'un enregistrement :

| Champ | Rôle |
|---|---|
| `schemaVersion` | Version du format et de la canonicalisation |
| `effectId`, `taskId` | Identité logique et rattachement à la tâche |
| `providerId`, `operationId` | Destination et action typée |
| `requestSha256`, `idempotencyKey` | Détection de divergence et déduplication |
| `state` | État validé par CORE |
| `createdAt`, `updatedAt` | Horodatages monotones au sein de l'enregistrement |
| `attemptCount` | Nombre d'envois effectivement réclamés |
| `authorizationRef` | Référence non secrète à la preuve d'approbation |
| `providerOperationRef` | Identifiant distant, s'il est fourni |
| `receiptSha256` | Empreinte d'un reçu minimal conservé |
| `lastErrorCode` | Code borné, sans contenu sensible |

Le journal ne stocke pas par défaut le corps complet de la requête, les pièces jointes, les jetons, les cookies ou les réponses brutes du provider. Si un provider exige un payload rejouable, celui-ci est conservé dans un stockage de payload séparé, chiffré, borné et lié par digest à l'enregistrement.

Contrat de stockage attendu :

- `loadAll / get` : lecture validée, avec échec fermé en cas de corruption ;
- `insertIfAbsent` : insertion atomique, identique = idempotente, différente = conflit ;
- `compareAndSet` : transition atomique conditionnée par l'état et la version attendus ;
- `listRecoverable` : inventaire borné des entrées à réconcilier ;
- `archiveTerminal` : archivage contrôlé sans effacer la preuve d'un effet.

Les implémentations hôtes devront fournir la confidentialité au repos et une écriture durable vérifiée. Sur Android, réutiliser la frontière Android Keystore existante ; sur PC, utiliser le coffre/keystore de la plateforme. Ne pas réutiliser directement le magasin de tâches comme stockage d'effets : leurs cycles de vie et leurs exigences de rétention diffèrent.

## 5. Machine à états

États proposés :

- `PREPARED` : intention durable, aucun appel provider n'a été autorisé par le dispatcher ;
- `DISPATCHING` : un worker a réclamé l'effet et peut être en train d'appeler le provider ;
- `SUCCEEDED` : résultat positif et reçu minimal enregistrés durablement ;
- `RETRYABLE_FAILURE` : échec explicitement classé comme n'ayant pas produit l'effet, retry autorisé selon la politique ;
- `TERMINAL_FAILURE` : refus ou échec non réessayable ;
- `UNKNOWN_REQUIRES_RECONCILIATION` : l'appel a pu réussir, mais le résultat n'est pas durablement connu ;
- `CANCELLED` : annulation confirmée avant tout effet, ou annulation distante confirmée.

Transitions autorisées :

| État courant | Transition | Condition |
|---|---|---|
| absent | `PREPARED` | intention valide, autorisation établie |
| `PREPARED` | `DISPATCHING` | claim atomique et revalidation de l'autorisation |
| `DISPATCHING` | `SUCCEEDED` | succès provider et reçu persistés |
| `DISPATCHING` | `RETRYABLE_FAILURE` | preuve fiable que l'effet n'a pas été appliqué |
| `DISPATCHING` | `TERMINAL_FAILURE` | rejet terminal explicite |
| `DISPATCHING` | `UNKNOWN_REQUIRES_RECONCILIATION` | timeout, crash, réponse perdue ou résultat impossible à établir |
| `UNKNOWN_REQUIRES_RECONCILIATION` | `SUCCEEDED` | lookup distant ou déduplication confirme l'effet |
| `UNKNOWN_REQUIRES_RECONCILIATION` | `RETRYABLE_FAILURE` | provider confirme que l'effet n'a pas eu lieu |
| `UNKNOWN_REQUIRES_RECONCILIATION` | `DISPATCHING` | uniquement si le provider garantit la déduplication par la même clé ou si l'absence d'effet est établie |
| `RETRYABLE_FAILURE` | `DISPATCHING` | retry borné, même clé et même empreinte |
| `PREPARED` | `CANCELLED` | aucun dispatch commencé |
| `DISPATCHING` | `CANCELLED` | seulement après preuve d'annulation/absence d'effet |

Aucune transition générique ne permet de passer directement de `UNKNOWN_REQUIRES_RECONCILIATION` à un nouvel envoi avec une nouvelle clé.

## 6. Contrat provider de réconciliation

Chaque adaptateur externe déclare explicitement l'un des niveaux suivants :

1. **Natif idempotent** : le provider accepte la clé d'idempotence et garantit la déduplication dans une fenêtre documentée. Les retries réutilisent la même clé et exactement la même empreinte.
2. **Interrogeable** : le provider permet de retrouver l'opération à partir d'une référence distante ou d'une clé de corrélation stable. CORE consulte l'état avant tout nouvel envoi.
3. **Non réconciliable** : le provider ne fournit ni déduplication garantie, ni lookup fiable. Après un résultat incertain, l'entrée reste bloquée en `UNKNOWN_REQUIRES_RECONCILIATION` et exige une résolution humaine ou une procédure spécifique documentée.

Un timeout, une fermeture de socket, une exception ou une absence de réponse ne sont jamais une preuve que le provider n'a rien exécuté. Un code HTTP d'erreur ne suffit pas non plus sans contrat précis du provider.

L'objectif n'est pas de promettre « exactement une fois » au niveau global : cette garantie est impossible sans coopération du système distant. Le système vise une livraison au moins une fois, avec déduplication provider lorsque disponible et blocage sûr dans les cas ambigus.

## 7. Autorisation, consentement et audit

- Les permissions et l'approbation humaine sont vérifiées par CORE avant création de l'intention.
- L'approbation est liée à l'action exacte : provider, opération, cible, empreinte de requête et portée autorisée.
- Le journal conserve une référence d'approbation et son horodatage, jamais un token réutilisable.
- À chaque dispatch ou reprise, CORE vérifie que l'autorisation est encore valide selon la politique de cette capacité. Une approbation expirée ou révoquée bloque un nouvel envoi.
- Une action déjà possiblement exécutée n'est pas « annulée » par la seule expiration de l'approbation : elle doit être réconciliée.
- Les événements d'audit référencent `effectId`, l'état précédent/nouveau, la clé ou son empreinte, le code de résultat et l'horodatage. Ils n'exposent pas les paramètres sensibles.
- L'échec d'écriture du journal ou de l'audit préalable bloque l'exécution. L'échec d'écriture du résultat après succès distant déclenche une réconciliation, jamais une déclaration de succès non persistée.

## 8. Fenêtres de panne couvertes

| Interruption | Reprise attendue |
|---|---|
| Avant la persistance de `PREPARED` | Aucun appel distant n'a été effectué ; l'intention peut être reconstruite |
| Après `PREPARED`, avant claim | Le dispatcher peut réclamer l'intention |
| Après `DISPATCHING`, avant l'appel | État ambigu par prudence ; réconciliation provider avant retry sauf preuve locale fiable que l'appel n'a pas commencé |
| Pendant l'appel | `UNKNOWN_REQUIRES_RECONCILIATION` |
| Après succès distant, avant persistance du reçu | Lookup distant ou même clé native ; jamais de nouvel effet aveugle |
| Après persistance de `SUCCEEDED` | Aucun nouvel appel ; retourner le reçu enregistré |
| Pendant archivage/nettoyage | Conserver l'enregistrement terminal jusqu'à confirmation du stockage d'archive |

Le journal et la tâche ne partagent pas nécessairement une transaction. L'enregistrement `PREPARED` doit donc précéder le dispatch et le rattachement à la tâche doit être réconciliable au redémarrage. Une tâche terminée ne doit pas masquer un effet encore incertain.

## 9. Intégration progressive

Ordre d'intégration recommandé :

1. **Contrat CORE (implémenté au niveau source)** : modèles, empreinte canonique, clé déterministe, états, validations et interface de stockage sont définis dans `OrionExternalEffectJournal.kt`. Aucun provider n'est connecté.
2. **Stockage Android (source présente)** : `AndroidKeystoreExternalEffectJournalStore` chiffre le snapshot de métadonnées en AES-GCM avec une clé dédiée Android Keystore, utilise `AtomicFile`, un verrou de fichier inter-processus complété par un verrou de processus, une insertion bornée et un compare-and-set version/état. La lecture valide le format complet et échoue fermée en cas de corruption, doublons, dépassement de taille/capacité ou clé manquante. Aucun payload provider, jeton ou reçu brut n'est conservé.
3. **Composition Android (source présente)** : `OrionApplication.onCreate()` instancie le magasin et le coordinateur CORE avant le runtime des agents. Le coordinateur recharge et valide le journal au démarrage. En cas d'erreur de récupération, la référence reste nulle et un indicateur `externalEffectJournalRecoveryRequired` est levé. Le vérificateur d'autorisation reste explicitement en refus par défaut ; aucune capacité/provider ne peut donc être autorisée par cette intégration seule. Aucun provider ni effet externe réel n'est connecté.
4. **Dispatcher CORE (source présente, sans provider réel)** : `OrionExternalEffectDispatcher.kt` impose la persistance `PREPARED`, puis la revalidation d'autorisation et le claim atomique `DISPATCHING` avant d'appeler un port d'exécution abstrait. Le port par défaut est désactivé et aucun adaptateur concret n'est enregistré. Les entrées existantes `SUCCEEDED`, `DISPATCHING` ou `UNKNOWN_REQUIRES_RECONCILIATION` ne sont jamais redispatchées. Une exception après entrée dans le port est classée inconnue, jamais comme une preuve de non-application.
5. **Réconciliateur CORE (source présente, sans lookup réel)** : `OrionExternalEffectReconciler.kt` ne traite que les entrées `UNKNOWN_REQUIRES_RECONCILIATION`. Il délègue une inspection en lecture seule à un port typé, transmet la clé d'idempotence stable, puis applique uniquement les preuves `Applied`, `NotApplied` ou `Indeterminate` au journal. Les exceptions et réponses indéterminées laissent l'effet bloqué. Le port par défaut est désactivé ; aucun provider concret ni lookup distant n'est enregistré. Le traitement par lot est séquentiel et borné.
6. **Supervision CORE (source présente, lecture seule)** : `OrionExternalEffectSupervisor.kt` produit un instantané borné avec décomptes par état, classification d'attention, ancienneté et références non secrètes. Les entrées `UNKNOWN_REQUIRES_RECONCILIATION` sont signalées pour réconciliation ; les `DISPATCHING` trop anciens sont signalés pour examen sans changement automatique d'état. Le superviseur ne déclenche aucun provider, retry, transition ou résolution humaine.
7. Migrer une seule capacité locale typée et non destructive pour valider le cycle sans dépendance distante.
8. Adapter ensuite les gateways externes une par une, en commençant par celles qui offrent une clé native ou un lookup fiable.
9. Définir séparément un protocole de résolution humaine, avec preuve d'identité, approbation liée à l'effet, motif borné et audit durable avant toute transition manuelle.
10. N'activer aucune action distante non réconciliable par défaut.

Ne pas envelopper automatiquement tous les handlers de `OrionCapabilityRegistry` : certaines capacités sont de simples lectures ou calculs locaux. La classification du caractère externe, de la réversibilité et du risque doit être explicite dans le descripteur ou le contrat typé de chaque opération.

## 10. Adaptations ciblées de l'existant

- **Capability Registry** : conserver son contrôle des permissions, confirmation à usage unique et audit. Le faire déléguer les capacités classées « effet externe » au dispatcher du journal après validation. Les événements `STARTED/FINISHED` restent un audit, pas la source de vérité de l'effet.
- **GitHub Tool Gateway** : remplacer la clé ad hoc de `replaceFileAndCommit` par la clé du journal. Définir aussi un contrat d'idempotence/réconciliation pour `createBranch` et `openPullRequest` avant de les traiter comme rejouables. Une recherche de branche/PR par corrélation doit être non ambiguë et contrôlée par le backend.
- **Automation Engine** : conserver les plans typés et les permissions ; seuls les plans dont l'adaptateur produit un effet externe passent par le journal. Les diagnostics et opérations purement locales ne doivent pas être forcés dans ce flux.
- **Agent Worker** : garder sa reprise de tâches. Lorsqu'une tâche reprend, les effets associés sont récupérés par `effectId` et réconciliés avant toute nouvelle invocation du provider.
- **Sync et révocation fédérée** : conserver leurs outboxes spécialisées tant que leurs garanties propres sont nécessaires. Une éventuelle abstraction commune ultérieure devra préserver les invariants de signature, digest, ACK, replay et révocation ; ce document ne demande pas leur remplacement.

## 11. Limites et critères d'acceptation avant activation

Le contrat n'est considéré opérationnel que lorsque le stockage chiffré, les transitions atomiques, le dispatcher, les adaptateurs et la récupération après panne sont tous réellement branchés et validés.

Avant toute activation externe, il faudra démontrer au minimum :

- insertion concurrente du même `effectId` sans double intention ;
- conflit si la même identité logique arrive avec un payload différent ;
- transition atomique et impossibilité de réclamer deux fois le même effet sans déduplication ;
- redémarrage dans chaque fenêtre de panne du tableau précédent ;
- récupération « provider a réussi, reçu local absent » ;
- expiration/révocation de l'approbation ;
- corruption ou indisponibilité du journal entraînant un refus fermé ;
- conservation des preuves et absence de secrets dans les journaux.

**État actuel :** le contrat CORE, le stockage Android chiffré, son initialisation dans `OrionApplication`, le dispatcher, le réconciliateur et le superviseur CORE sont présents au niveau source. Le dispatcher persiste l'intention, refuse les doublons déjà terminés/en cours/ambigus, demande le claim au journal et classe les résultats positifs, explicitement non appliqués ou ambigus. Le réconciliateur ne fait que consulter les effets inconnus via un port de lecture seule et conserve le blocage en l'absence de preuve fiable. Le superviseur fournit des décomptes et des alertes en lecture seule ; il n'effectue aucune transition ni résolution humaine. Les ports d'exécution et de réconciliation par défaut sont désactivés ; aucun adaptateur concret, lookup distant ni connexion à une capacité réelle n'est enregistré. Le vérificateur d'autorisation de la composition Android reste deny-by-default, ce qui bloque le claim. Le système n'est donc pas opérationnel et aucune garantie d'exécution exactement une fois n'est revendiquée. L'intégration reste à compiler, tester et valider sur appareil avant toute activation.


## 12. Transaction de résolution humaine auditée

La conception détaillée de la transaction de stockage est définie dans
`ORION_EXTERNAL_EFFECT_HUMAN_RESOLUTION_STORAGE.md`. Elle exige une seule
écriture atomique du snapshot chiffré contenant la transition d'effet, l'événement
append-only et la consommation de l'approbation. Le format actuel v1 reste
inchangé tant que le codec v2, sa migration, les limites d'audit et la primitive
transactionnelle n'ont pas été conçus et validés. Cette étape est documentaire :
aucun code de résolution humaine ni aucune activation fournisseur n'est présent.

## 13. Modèles CORE de résolution humaine — source présente, non intégrée

Le fichier `OrionExternalEffectHumanResolutionModels.kt` définit les contrats
versionnés de l'événement d'audit, des décisions et résultats de vérification,
de la consommation d'approbation à usage unique et des résultats de transaction.
Les modèles valident les liaisons à l'identité exacte de l'effet et utilisent un
digest canonique versionné. Ils ne modifient pas le journal v1 ni le stockage
Android. La transaction audit + nonce + transition reste non implémentée ;
aucun flux de résolution humaine n'est opérationnel. Cette brique n'a été ni
compilée ni testée.


## 14. Politique de capacité et de rétention v2 — spécification

La politique initiale du futur snapshot Android v2 fixe 4 096 entrées d'effet,
2 048 événements d'audit, 4 096 digests de nonces consommés, 64 événements
maximum par effet, 1 536 octets par événement et 8 Mio de snapshot clair avec
512 Kio de réserve. Le contrôle de taille sérialisée est cumulatif et reste
autoritaire : les plafonds de compte ne garantissent pas leur coexistence
maximale.

Aucune collection n'est purgée automatiquement. Les effets actifs restent
locaux ; les effets terminaux ne pourront être archivés qu'après preuve de
réception et vérification, avec tombstone local. Les événements d'audit n'ont
pas d'expiration automatique et les digests de nonces consommés sont conservés
localement pour empêcher les rejeux hors ligne. À capacité atteinte, les
écritures auditables échouent fermées avec `LIMIT_REACHED`, sans transition
partielle ni suppression compensatoire.

Les détails, le protocole d'archivage futur et les limites de cette politique
sont définis dans `ORION_EXTERNAL_EFFECT_HUMAN_RESOLUTION_STORAGE.md`.
Cette politique est documentaire : elle n'altère pas le magasin v1 et aucun
archivage ou mécanisme de saturation n'est encore opérationnel.


## 15. Contrat de format v2 et migration — intégration source non validée

Le contrat v2 définit le format binaire, le magic/AAD AES-GCM distinct, le
décodage borné et la migration pure v1→v2. Le magasin Android contient désormais
au niveau source un lecteur multi-format et le migrateur connecté à la première
mutation réelle. Une lecture seule décode et migre uniquement en mémoire ; une
mutation effective encode le snapshot v2, vérifie son aller-retour avant
publication, puis effectue une seule écriture AtomicFile. Le magic v1, son AAD
et l'alias Keystore historique sont conservés. Un format inconnu ou un v2
invalide échoue fermé, sans fallback vers v1.

Cette intégration source n'a pas été compilée, testée ni validée sur appareil.
Le comportement runtime reste donc non confirmé.


## 16. Modèle et codec de snapshot v2 — source CORE

`OrionExternalEffectSnapshotV2.kt` contient le modèle logique v2, le codec
binaire déterministe à sortie bornée, le décodage strict et la migration pure
des seules entrées v1 validées vers une génération 0 avec collections d'audit
et de consommations vides. Le validateur contrôle les identités, les limites,
le chaînage append-only et les liaisons entre événements et consommations.

Cette brique reste isolée du magasin Android. Le format v1 est toujours le
seul format lu/écrit par le runtime ; aucune migration de fichier, aucun
chiffrement v2 et aucune validation par test/build/appareil n'ont été réalisés.
