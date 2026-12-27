# Codec du snapshot v2 et migration v1 → v2

**Statut :** modèle logique et codec binaire CORE présents ; lecteur multi-format Android, enveloppe AEAD v2 et migration v1→v2 intégrés au niveau source dans le magasin, mais non compilés, non testés et non validés sur appareil.

## 1. Objectif et invariants

Le format v2 doit étendre le snapshot chiffré actuel sans modifier la signification des entrées d'effet v1. La migration doit être déterministe, bornée, atomique et récupérable après interruption.

Invariants non négociables :

- v1 reste lisible jusqu'à ce qu'une écriture v2 complète soit finalisée ;
- aucun champ v1 n'est perdu, réinterprété ou normalisé silencieusement ;
- aucun événement d'audit historique ni nonce consommé fictif n'est fabriqué ;
- aucune clé Keystore manquante n'est régénérée lorsqu'un snapshot existe ;
- un format inconnu ou une authentification invalide entraîne un échec fermé, jamais une tentative de décodage alternative ;
- un snapshot v2 authentifié mais invalide n'est jamais rétrogradé en v1 ;
- la migration et l'opération métier qui déclenche la première écriture v2 sont publiées dans un seul remplacement atomique ;
- aucun test, build ou accès appareil n'est implicite dans cette spécification.

## 2. Enveloppe chiffrée

Le stockage conserve AES-256-GCM, nonce aléatoire de 12 octets et tag de 128 bits. Le même alias Keystore existant `orion.external-effects.aes256.v1` doit rester disponible pour lire les snapshots v1. Ne pas changer ni régénérer cet alias pendant la migration : le suffixe de l'alias est historique et ne constitue pas le numéro de format.

Enveloppe v1 existante :

```
MAGIC_V1 || NONCE_12 || CIPHERTEXT_AND_TAG
```

Enveloppe v2 proposée :

```
MAGIC_V2 || NONCE_12 || CIPHERTEXT_AND_TAG
```

`MAGIC_V2` doit être une constante ASCII distincte et non ambiguë, par exemple `ORION-EXT-EFFECT-AEAD-V2`. Les octets exacts de la constante sont aussi les données associées AES-GCM (AAD). Le nonce n'est jamais réutilisé avec la même clé. Les tailles minimale et maximale de l'enveloppe sont vérifiées avant allocation.

Le lecteur identifie le format par comparaison exacte du préfixe. Il ne tente qu'un seul déchiffrement correspondant au magic détecté. Magic tronqué, inconnu, nonce invalide, tag GCM invalide ou fichier hors limites : récupération requise.

## 3. Payload clair v2 — encodage binaire déterministe

Le codec reste un format binaire strict, compatible avec l'approche `DataInputStream/DataOutputStream` déjà utilisée. Il n'ajoute pas de dépendance JSON ni de sérialisation polymorphe.

Ordre des champs :

1. `formatVersion: Int = 2`
2. `snapshotGeneration: Long`, initialisé à 0 après migration v1 et incrémenté exactement de 1 à chaque commit v2
3. `effectCount: Int`
4. `auditEventCount: Int`
5. `approvalConsumptionCount: Int`
6. entrées d'effet v1 dans l'ordre canonique existant
7. événements d'audit v1 de modèle, dans l'ordre append-only
8. consommations d'approbation v1 de modèle, dans l'ordre d'insertion

Les enregistrements d'effet conservent exactement le même ordre et les mêmes limites de champs que le codec v1 : schema, identité, idempotency key, état, timestamps, version, attempts, authorization ref, provider ref, receipt digest et error code. Aucun changement d'interprétation n'est permis pendant la migration.

Chaque chaîne est encodée UTF-8 avec longueur entière signée sur 4 octets, big-endian, puis octets. Les champs nullable utilisent un booléen suivi du champ lorsqu'il est présent, comme v1. Les tailles sont vérifiées avant lecture/allocation. UTF-8 mal formé, booléen hors domaine, enum inconnu, longueur négative, dépassement de champ, nombre d'éléments excessif ou données terminales supplémentaires invalident tout le snapshot.

Chaque événement et chaque consommation est précédé d'un entier de longueur du corps (big-endian) ; cette longueur inclut le corps mais exclut son propre préfixe de 4 octets. La limite publiée de 1 536/512 octets couvre le préfixe et le corps. Le codec vérifie donc au plus 1 532/508 octets de corps respectivement. Les enregistrements d'audit sérialisent dans l'ordre des propriétés du modèle `OrionExternalEffectAuditEvent`, avec enums écrits par noms stables, valeurs nullable explicitement balisées et digest d'événement inclus. Les consommations sérialisent les propriétés de `OrionExternalEffectApprovalConsumption`. L'ordre de sérialisation ne dépend jamais de l'ordre d'une Map ni de la locale.

## 4. Validation après décodage

Le lecteur valide avant d'exposer le modèle :

- génération non négative ;
- chaque collection dans sa borne dure ;
- identifiants d'effet, eventId, transactionId et digest uniques selon leur espace de noms ;
- aucune répétition de digest de nonce consommé ;
- maximum de 64 événements par effet ;
- chaque événement `isValid()`, lié à l'identité de l'effet conservée ;
- chaînage `previousEventDigest` continu dans l'ordre canonique ; premier événement avec digest précédent nul uniquement au début de chaîne ;
- chaque consommation `isValid()` et associée à un événement existant avec `matches(event)` ;
- transactionId unique et cohérence des résultats de transaction ;
- taille claire totale inférieure ou égale à 8 Mio, admission d'écriture inférieure ou égale à 7,5 Mio ;
- absence de données terminales supplémentaires.

Les invariants globaux sont vérifiés après validation des compteurs et avant la construction de structures proportionnelles aux nombres annoncés. Le codec utilise un flux de sortie borné : il arrête l'encodage dès que le budget de 7,5 Mio est dépassé au lieu de laisser croître un `ByteArrayOutputStream` sans contrôle.

## 5. Migration déterministe v1 → modèle v2

Le migrateur reçoit uniquement un snapshot v1 déjà déchiffré et validé. Il produit :

- les mêmes entrées d'effet, octet métier pour octet métier ;
- `snapshotGeneration = 0` ;
- une collection d'audit vide ;
- une collection de consommations vide.

Aucun événement de revue ou de consommation n'est déduit des états terminaux existants. Les événements historiques ne peuvent pas être reconstruits de manière fiable à partir des entrées d'effet.

Le migrateur est une fonction pure : même entrée validée, même modèle logique v2. Il ne lit ni l'horloge, ni le réseau, ni le Keystore, ni un service d'identité. Il ne modifie aucun fichier.

## 6. Politique de lecture et première écriture

Le lecteur peut exposer un snapshot v1 validé en mémoire sans le réécrire. Une lecture seule ne provoque pas de migration ni de changement de fichier.

La première opération qui doit réellement écrire :

1. acquiert les verrous processus et OS existants ;
2. lit et authentifie le snapshot sous verrou ;
3. décode v1 ou v2 selon le magic ;
4. si v1, construit le modèle v2 en mémoire ;
5. applique l'opération métier à ce modèle, avec toutes les validations et limites ;
6. incrémente la génération (0 → 1 pour la première écriture migrée) ;
7. encode le snapshot v2 avec flux borné ;
8. chiffre en AES-GCM avec `MAGIC_V2` en AAD ;
9. valide en mémoire l'enveloppe chiffrée en la déchiffrant et en décodant le résultat avant de remplacer le fichier ;
10. écrit et synchronise via `AtomicFile`, puis appelle `finishWrite`.

Il ne faut pas effectuer une migration v1→v2 séparée suivie d'une deuxième écriture pour l'opération métier : cela crée un état intermédiaire inutile et double les points d'interruption. La migration et la première mutation sont un seul commit.

Une opération qui ne modifie rien (par exemple une insertion identique déjà existante) ne doit pas forcer une migration.

## 7. Interruption et récupération

- Avant `startWrite` : v1 reste intact.
- Pendant l'écriture du fichier temporaire : `AtomicFile` conserve son mécanisme de sauvegarde ; le lecteur ne traite jamais un fichier temporaire comme un snapshot commité.
- Après synchronisation du temporaire mais avant `finishWrite` : reprise selon les garanties `AtomicFile`, puis validation du snapshot sélectionné.
- Après finalisation : v2 est la source de vérité.
- Si l'issue d'une opération est inconnue, relire sous verrou et rechercher `transactionId` (pour les transactions humaines) ou l'effet/version attendus. Ne jamais répéter à l'aveugle.
- Si base et sauvegarde sont toutes deux présentes, laisser `AtomicFile.openRead()` appliquer sa règle de récupération, puis authentifier et valider le résultat ; ne pas choisir simplement le fichier le plus grand.
- Si le fichier est absent alors que la clé existe, si la clé est absente alors que le fichier existe, ou si la récupération AtomicFile ne produit aucun snapshot authentifiable : état récupération requise. Ne pas générer de nouvelle clé.

Le snapshot v2 n'est pas rétrogradé en v1. Une version future inconnue est refusée sans écriture.

## 8. Séparation des responsabilités

- Codec : encodage/décodage déterministe et borné, sans Android.
- Modèle snapshot : collections, génération et validation d'invariants globaux.
- Migrateur : transformation pure v1 validé → modèle v2.
- Adaptateur Android : Keystore, AES-GCM, verrous, AtomicFile et politique de récupération.
- Coordinateur CORE : construit les transactions métier ; il ne contourne pas le magasin atomique.

Le magasin ne doit pas exposer de mutateurs séparés pour l'événement, le nonce et l'entrée d'effet. La transaction composée demeure une seule opération atomique.

## 9. Limites et critères de sortie

Le modèle logique v2 et le codec de payload binaire borné sont présents dans CORE. Le magasin Android dispose maintenant, au niveau source, d'un lecteur multi-format v1/v2 et d'une migration en mémoire v1→v2. Les lectures seules ne réécrivent pas le fichier ; la première mutation réelle encode et chiffre le snapshot v2, vérifie son aller-retour en mémoire, puis publie migration et mutation dans une seule écriture AtomicFile. Le magic v1, son AAD et l'alias Keystore historique sont conservés pour la lecture. Aucun fallback v2→v1 n'est permis. Cette intégration n'a pas été compilée, testée ni validée sur appareil et ne doit pas être considérée opérationnelle.

Avant activation, l'implémentation devra notamment démontrer par tests ciblés : fixtures v1 réelles, round-trip v2, limites exactes et dépassées, UTF-8 invalide, enums inconnus, données terminales, altération du tag, migration répétée, crash aux frontières AtomicFile, clé absente, snapshot absent, doublons, chaînage d'audit invalide et préservation intégrale des entrées v1. Ces validations restent interdites pendant la phase de travail actuelle et ne sont pas simulées par cette documentation.
