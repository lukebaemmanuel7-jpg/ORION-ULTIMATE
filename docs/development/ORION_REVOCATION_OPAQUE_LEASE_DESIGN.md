# ORION — conception du bail opaque de livraison des révocations

Date : 2026-12-09  
Statut : implémentation initiale intégrée sur la branche de convergence ; validation d'exécution encore requise.

## Pourquoi remplacer le fencing temporel

Le fencing actuel compare `expectedLeaseUpdatedAtEpochSeconds` à l'horodatage `updatedAtEpochSeconds` de la ligne IN_FLIGHT. Il bloque le worker ancien lorsque le bail a été repris avec un timestamp strictement supérieur, mais il confond l'identité du propriétaire et l'heure système.

Risques résiduels :
- deux acquisitions peuvent partager le même timestamp à la seconde près si la reprise et la nouvelle acquisition ne changent pas l'horloge de façon strictement monotone ;
- une horloge murale reculant ou étant restaurée peut empêcher une reprise ou rendre les comparaisons ambiguës ;
- un timestamp est une donnée de temps, pas une capacité de possession imprévisible.

## Contrat cible

Introduire un identifiant de bail opaque, généré par un CSPRNG (UUID v4 ou 256 bits aléatoires encodés en hexadécimal), indépendant de l'horloge.

1. Chaque transition PENDING → IN_FLIGHT génère un nouveau leaseId.
2. Chaque reprise IN_FLIGHT expirée génère un nouveau leaseId, différent du précédent, et incrémente attempts comme aujourd'hui.
3. Le leaseId est présent si et seulement si state == IN_FLIGHT.
4. ACK et retry exigent le leaseId capturé par le worker à l'acquisition. Un token absent, malformé ou différent retourne CONFLICT.
5. Toute transition hors de IN_FLIGHT efface le leaseId.
6. Une mise à jour IN_FLIGHT → IN_FLIGHT est permise uniquement pour la récupération d'un bail expiré : token différent, timestamp strictement croissant, attempts + 1, code DELIVERY_LEASE_EXPIRED.
7. Le leaseId n'est jamais envoyé sur le réseau, inclus dans l'ACK, journalisé en clair ou dérivé d'un event ID.
8. Les octets de l'événement signé restent immuables. Le token ne remplace ni la signature ni la vérification de l'ACK.

## API recommandée

Créer un type immuable `OrionFederationRevocationDeliveryClaim` qui contient :
- `eventId`
- `exactEventBytes` (copie défensive)
- `leaseId`

Remplacer progressivement `claimForDelivery(): ByteArray?` par `claimDelivery(): OrionFederationRevocationDeliveryClaim?`. Le coordinateur conserve le leaseId local à son appel et le transmet à `acceptAck` et `scheduleRetryWithBackoff`. Éviter de recharger le token via un snapshot séparé après le claim.

Les anciennes méthodes fenced par timestamp ne doivent pas rester une voie d'écriture concurrente en production : migration des callsites et suppression/dépréciation contrôlée dans une même série de changements.

## Persistance Android et migration

Le snapshot Android est chiffré AES-GCM, encodé en binaire VERSION=1. La migration doit :
- introduire VERSION=2 et un champ leaseId borné (par exemple 64 caractères ASCII) dans chaque ligne ;
- décoder V1 explicitement, sans tenter de lire V1 comme V2 ;
- convertir les lignes V1 PENDING et terminales avec leaseId=null ;
- convertir les lignes V1 IN_FLIGHT en PENDING avec échéance immédiate et code d'audit `LEGACY_LEASE_REISSUE_REQUIRED`, ou les garder non livrables jusqu'à reprise explicite. Préférer la remise en PENDING avec compteur conservé, car aucun ancien worker ne survit légitimement à une mise à niveau de processus ;
- écrire le snapshot V2 chiffré et atomique avant de considérer la migration terminée ;
- conserver les mêmes clés/AAD de chiffrement afin de ne pas provoquer une rotation de clé implicite. Si l'AAD doit changer, définir une migration crypto séparée ;
- rejeter les versions inconnues, les tokens malformés et les combinaisons état/token invalides ;
- appliquer les mêmes invariants au magasin Android et au CORE, en défense en profondeur.

L'archive ACK ne doit jamais contenir de leaseId actif : un ACK terminal implique leaseId=null. La comparaison de snapshot d'archive doit inclure l'invariant null.

## Matrice de tests à ajouter

CORE :
- claim PENDING renvoie un token non vide et persiste exactement ce token ;
- deuxième claim avant expiration échoue ;
- reprise après expiration renvoie un token différent ;
- ancien token ne peut ni ACK ni retry après reprise ;
- nouveau token peut ACK ou retry ;
- token vide, malformé ou arbitraire retourne CONFLICT/INVALID selon contrat ;
- transitions PENDING, ACKNOWLEDGED, REJECTED, CONFLICT et EXHAUSTED ont leaseId=null ;
- copie détachée conserve la valeur mais ne partage aucun tableau d'octets ;
- deux claims avec le même timestamp restent distincts.

Android :
- round-trip V2 et redémarrage conservent le token IN_FLIGHT ;
- migration V1 pour chaque état ;
- V1 IN_FLIGHT n'est jamais repris avec un ancien fencing timestamp ;
- corruption/troncature/version inconnue échoue fermé ;
- transition de même état avec token modifié est refusée ;
- archive ACK ne contient aucun token et conserve l'intégralité du snapshot.

Coordinateur :
- capture le claim une seule fois ;
- transporte qui dépasse le délai ne peut plus enregistrer ACK/retry avec l'ancien token ;
- deux coordinateurs concurrents ne peuvent pas posséder le même token ;
- réponse tardive après reprise retourne OUTBOX_ERROR/CONFLICT sans mutation.

## Ordre d'implémentation

1. Modèle CORE + validation d'état + type DeliveryClaim.
2. Méthodes claim/ACK/retry par token et tests unitaires CORE.
3. Encodeur/décodeur Android V2 + migration V1 + tests instrumentés isolés.
4. Coordinateur et tous les callsites/tests alignés.
5. Relecture globale des constructeurs, copies, fixtures et stores mémoire.
6. Exécution JVM/Android/Termux dans un environnement outillé, avant toute activation sur appareil.

## Limites

Ce document ne constitue pas une implémentation ni une preuve de correction. Tant que les six étapes ne sont pas terminées et testées, le fencing temporel existant reste le mécanisme effectif. Ne pas annoncer la livraison comme « opaque-token fenced » avant migration, lecture après redémarrage et tests de concurrence.


## État d'implémentation — 2026-12-09

Une première implémentation du contrat a été intégrée sur `convergence/orion-unified-20261208` :

- CORE : champ `leaseId` optionnel mais obligatoire et UUID v4 valide exactement lorsque l'état est `IN_FLIGHT` ; nul pour PENDING et tous les états terminaux.
- CORE : nouvelle API `claimDelivery()` renvoyant un `OrionFederationRevocationDeliveryClaim` avec copie des octets et token opaque ; chaque acquisition et chaque reprise génère un nouvel UUID.
- CORE : `acceptAck` et `scheduleRetryWithBackoff` exigent le token, et non plus le timestamp ; token obsolète ou incorrect => `CONFLICT`.
- CORE : toute transition hors de IN_FLIGHT efface le token ; le contrôle de transition exige un token différent lors d'une reprise IN_FLIGHT → IN_FLIGHT.
- Coordinateur : capture le claim une fois et conserve son token localement jusqu'à l'ACK ou au retry ; le token n'est pas transmis au transport.
- Android : format binaire chiffré VERSION=2, token inclus dans le snapshot ; décodage explicite de VERSION=1. Les anciennes lignes IN_FLIGHT sont réémises en PENDING avec `LEGACY_LEASE_REISSUE_REQUIRED`, sans réutiliser l'ancien bail, puis réécrites atomiquement en V2.
- Tests ajoutés/ajustés : unicité et rejet des tokens périmés, ACK tardif après reprise, persistance du token après redémarrage, migration d'un snapshot V1 chiffré.

L'ancien accesseur `claimForDelivery()` est conservé comme compatibilité de lecture des octets, mais il ne fournit pas de voie de validation : ACK et retry exigent toujours un `leaseId`. Les nouveaux appels doivent utiliser `claimDelivery()`.

**État de preuve :** les modifications ont été relues sur GitHub. Les tests JVM et instrumentés sont écrits mais n'ont pas été exécutés dans cette session. La migration V1/V2 et la concurrence restent donc à valider par exécution avant déploiement.
