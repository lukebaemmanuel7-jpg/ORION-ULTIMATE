# Protocole de résolution humaine auditée des effets externes

**Statut :** spécification de conception uniquement. Aucun mécanisme de résolution humaine n'est activé par ce document.

## 1. Objectif et frontière de confiance

Ce protocole encadre l'examen humain d'un effet externe resté dans
`UNKNOWN_REQUIRES_RECONCILIATION`. Il ne constitue ni un dispatcher, ni un
adaptateur fournisseur, ni une preuve que l'effet distant a eu lieu ou n'a pas
eu lieu.

La résolution doit préserver trois propriétés :

- aucune répétition aveugle d'une opération incertaine ;
- aucune transition d'état fondée sur une simple affirmation ou un clic ;
- une trace durable permettant de reconstruire qui a examiné quoi, sur quelle
  preuve, avec quelle autorisation et quel résultat.

Le CORE reste l'autorité de la machine à états. L'interface, un agent, un
opérateur ou un modèle ne peut pas écrire directement dans le journal.

## 2. Cible immuable de la revue

Toute revue est liée à une version précise de l'entrée et à son identité
complète. Le dossier de revue doit contenir au minimum :

- `effectId` et `taskId` ;
- `providerId` et `operationId` ;
- `requestSha256` et la clé d'idempotence (ou son empreinte affichable) ;
- l'état attendu, obligatoirement
  `UNKNOWN_REQUIRES_RECONCILIATION` pour une résolution d'incertitude ;
- la version du journal observée et son `updatedAtEpochMillis` ;
- le code d'erreur courant, sans contenu sensible.

La revue est invalide si l'identité, l'empreinte, l'état ou la version changent
entre l'affichage de la demande et sa confirmation. Le CORE relit l'entrée au
moment de l'engagement et applique un compare-and-set sur la version et l'état
attendus. Une ancienne page ou une ancienne approbation ne peut donc pas agir
sur une nouvelle version.

## 3. Décisions humaines permises

Le protocole distingue une **décision de revue** d'une **preuve d'exécution**.
Les choix humains sont limités aux dispositions suivantes :

1. **Demander une réconciliation technique** : l'entrée reste inconnue et
   bloquée ; une source fiable doit être interrogée.
2. **Maintenir le blocage / escalader** : aucune transition du journal ; la
   revue est clôturée ou transférée dans le registre d'audit.
3. **Présenter une preuve d'application** : le dossier est transmis au
   vérificateur de preuve. Il ne devient `SUCCEEDED` que si une preuve fiable,
   vérifiée et liée à cette requête fournit les éléments exigés par le contrat
   provider, notamment un reçu dont l'empreinte peut être enregistrée.
4. **Présenter une preuve de non-application** : le dossier est transmis au
   vérificateur. Il ne devient `RETRYABLE_FAILURE` que si une preuve fiable
   du provider établit que l'opération n'a pas été appliquée. La politique de
   retry et l'autorisation doivent ensuite être revérifiées par CORE.
5. **Signaler une divergence ou une fraude présumée** : maintien du blocage et
   escalade sécurité ; aucun retry ni changement d'état.

Une déclaration de l'opérateur, une capture d'écran non authentifiée, un
courriel isolé, un timeout, une exception, un code HTTP générique ou
l'absence de résultat dans une recherche non exhaustive ne constituent pas,
à eux seuls, une preuve d'application ou de non-application.

Il n'existe pas de bouton « forcer le succès », « forcer l'échec » ou «
réessayer quand même ». Une opération déjà passée en dispatch ne peut pas être
marquée `CANCELLED` par une résolution humaine. L'annulation reste soumise à
une preuve d'annulation distante et à un contrat dédié ; le contrat actuel
n'autorise `cancel` que depuis `PREPARED`.

## 4. Preuves et provenance

Chaque élément de preuve doit être décrit par un manifeste borné :

- type de source et fournisseur émetteur ;
- identifiant de la ressource distante ou référence de corrélation ;
- date de collecte et fenêtre temporelle couverte ;
- identité du vérificateur technique et méthode de vérification ;
- empreinte cryptographique du document ou reçu présenté ;
- résultat structuré : appliqué, non appliqué ou indéterminé ;
- lien explicite avec `providerId`, `operationId`, `effectId` et
  `requestSha256`.

Le contenu brut, les secrets, les jetons, les cookies et les données sans
rapport avec l'effet ne sont pas copiés dans le journal. Si une pièce doit être
conservée, elle réside dans un stockage de preuves séparé, chiffré, à accès
contrôlé, avec taille et rétention bornées ; le journal ne conserve que sa
référence opaque et son digest.

Le vérificateur doit appliquer les règles propres au provider : authenticité de
la source, portée du compte, correspondance exacte de la requête, fraîcheur,
unicité et exhaustivité du résultat. Si l'un de ces contrôles échoue, la
conclusion est indéterminée et l'effet reste bloqué.

## 5. Authentification et approbation action-bound

L'identité du réviseur doit être authentifiée par le host, et non fournie
librement par le client. L'approbation est courte durée, à usage unique et
liée à l'empreinte canonique d'un dossier comprenant :

- l'identité complète de l'effet et `requestSha256` ;
- l'état et la version attendus du journal ;
- la décision demandée ;
- le digest et la provenance de chaque preuve ;
- le niveau de risque et la portée de l'autorisation ;
- l'identité du réviseur, l'horodatage d'émission et l'expiration ;
- un nonce non réutilisable.

Toute modification d'un champ invalide l'approbation. CORE revérifie au
moment de l'engagement l'authentification, les permissions actuelles,
l'expiration, la révocation, le nonce et la correspondance exacte du dossier.
Un refus par défaut s'applique si le service d'autorisation ou l'audit est
indisponible.

Pour les opérations à impact élevé, une politique de double contrôle peut
exiger deux réviseurs distincts. Le second réviseur doit approuver le même
dossier et les mêmes preuves ; il ne peut pas remplacer ou élargir la requête.

## 6. Audit durable et atomicité

Une résolution effective exige une écriture atomique coordonnée entre :

1. l'événement append-only de revue ;
2. la consommation de l'approbation et du nonce ;
3. la transition du journal, si et seulement si la preuve vérifiée autorise
   une transition existante.

L'interface de stockage actuelle
`OrionExternalEffectJournalStore` ne fournit pas cette transaction composée.
Il est donc interdit d'implémenter la résolution en faisant successivement
une écriture d'audit indépendante puis un `compareAndSet`, ou l'inverse :
une panne entre les deux produirait une transition sans preuve d'audit ou un
audit décrivant une transition non effectuée.

Avant activation, il faut concevoir une frontière de stockage transactionnelle
dédiée, ou une primitive atomique équivalente, qui garantit l'ensemble de ces
écritures. Elle doit être résistante aux reprises, aux appels concurrents,
aux doublons de nonce et aux interruptions de processus. Un échec doit
retourner un résultat explicite et ne jamais être interprété comme un succès.

Le journal d'audit doit être append-only au niveau logique. Une correction
s'effectue par un nouvel événement qui référence l'événement précédent ;
aucune réécriture silencieuse ni suppression de trace n'est permise.

## 7. Schéma logique d'un événement

Un futur événement de résolution devrait contenir des champs bornés tels que :

| Champ | Fonction |
|---|---|
| `eventId` | Identifiant unique et stable de l'événement |
| `effectId` | Effet concerné |
| `identityDigest` | Empreinte de l'identité complète |
| `requestSha256` | Empreinte exacte de la requête |
| `observedState`, `observedVersion` | État/version examinés |
| `decision` | Disposition humaine choisie |
| `evidenceDigest`, `evidenceRef` | Preuve et référence contrôlée |
| `verificationResult` | Applied, NotApplied ou Indeterminate |
| `reviewerRef` | Référence non secrète à l'identité authentifiée |
| `approvalDigest` | Empreinte de l'approbation action-bound |
| `timestamp` | Horodatage de l'événement |
| `resultingState`, `resultingVersion` | Résultat réel après CAS, le cas échéant |
| `reasonCode` | Motif contrôlé, borné et non sensible |

Le motif libre, s'il est autorisé pour le contexte, doit être limité en taille,
filtré contre les secrets et conservé séparément selon une politique de
rétention. Il ne doit jamais remplacer un code de décision structuré.

## 8. Correspondance avec la machine à états existante

Le protocole ne crée aucune transition implicite. Pour une entrée
`UNKNOWN_REQUIRES_RECONCILIATION` :

- preuve provider vérifiée `Applied` : appeler le chemin existant de
  réconciliation qui conduit à `SUCCEEDED`, avec reçu et référence valides ;
- preuve provider vérifiée `NotApplied` : appeler le chemin existant de
  réconciliation qui conduit à `RETRYABLE_FAILURE` ou
  `TERMINAL_FAILURE` selon la limite de tentatives ;
- preuve absente, contestée, périmée ou indéterminée : conserver
  `UNKNOWN_REQUIRES_RECONCILIATION` ;
- décision de blocage ou d'escalade : conserver l'état courant et enregistrer
  uniquement la disposition de revue dans l'audit atomique.

La revue humaine ne doit pas fabriquer un
`OrionExternalEffectReconciliation.Applied` ou `NotApplied`. Seul un
vérificateur de preuve digne de confiance peut produire ce résultat structuré.
La revue humaine autorise l'examen et atteste la décision de gouvernance ; elle
ne se substitue pas à la preuve technique du provider.

## 9. Reprise, concurrence et idempotence de la revue

- Une même soumission de revue réutilise son `eventId` et son nonce ; une
  répétition retourne le résultat déjà enregistré sans dupliquer l'événement.
- Deux réviseurs concurrents ne peuvent pas engager deux décisions sur la même
  version : un seul CAS peut réussir.
- Si le CAS échoue, la revue devient obsolète et doit être rechargée ; aucune
  tentative automatique sur la nouvelle version n'est permise.
- Après interruption, CORE relit l'événement durable et l'entrée du journal
  pour déterminer si la transaction composée a été validée.
- Si le stockage ou l'audit est indisponible, l'effet reste bloqué et
  l'interface signale explicitement que la décision n'a pas été engagée.

## 10. Conditions préalables à l'implémentation

Avant d'écrire le code de résolution, appliquer le contrat détaillé de\n`ORION_EXTERNAL_EFFECT_HUMAN_RESOLUTION_TRANSACTION.md`, qui fixe la frontière\nde confiance, la primitive transactionnelle, les règles d'idempotence et les\nlimites du snapshot. Les conditions techniques restent :

1. définir le modèle de menace, les rôles de réviseur et les seuils de double
   contrôle ;
2. définir le format versionné de l'événement et la politique de rétention ;
3. ajouter au stockage une primitive transactionnelle audit + consommation
   d'approbation + CAS, avec migration et récupération ;
4. spécifier les vérificateurs de preuves par provider, sans fallback permissif ;
5. intégrer le protocole à la supervision en lecture seule sans lui donner le
   pouvoir de modifier les états ;
6. définir les tests de concurrence, de rejeu, d'expiration, de révocation,
   d'interruption et de corruption avant toute activation.

## 11. État d'implémentation

Cette spécification est documentaire. Le journal actuel ne possède pas de
registre d'événements de résolution, de transaction audit + CAS, de vérificateur
de preuve humaine ni de flux d'approbation dédié. Le vérificateur Android
reste deny-by-default ; les ports d'exécution et de réconciliation par défaut
restent désactivés. Aucun fournisseur externe n'est connecté.

En conséquence, aucune résolution humaine réelle n'est disponible et aucune
entrée inconnue ne peut être forcée vers un état terminal par ce protocole.
La prochaine étape technique, après revue de cette conception, sera de
concevoir la primitive transactionnelle du stockage et son schéma versionné,
avant toute interface ou activation.
