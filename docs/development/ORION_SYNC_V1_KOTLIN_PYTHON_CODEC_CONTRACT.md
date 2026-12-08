# ORION Sync v1 — contrat du codec Kotlin/Python

Statut : spécification d'intégration issue de l'audit statique du 2026-12-09. Ce document ne prétend pas que le codec Kotlin existe ni que les tests sont exécutés.

## Décision d'architecture

Le codec appartient à `orion-core` (Kotlin/JVM 17), sans dépendance Android. Le codec Python de référence reste `termux-runtime/orion_sync_protocol.py` et `orion_sync_batch.py`. Le réseau, les clés privées, le stockage de confiance et l'application des enregistrements restent hors du codec : ils sont injectés par les adaptateurs de plateforme.

Ne pas ajouter un parseur JSON artisanal qui ne détecterait pas les clés dupliquées. Le parseur choisi devra être compatible JVM et offrir un contrôle explicite des doublons, des types numériques, des champs inconnus et des limites de taille. La sérialisation canonique doit être indépendante de l'ordre d'insertion des maps.

## Règles JSON communes

- UTF-8 strict, sans BOM.
- Objet JSON canonique : clés triées lexicographiquement, séparateurs `,` et `:` sans espaces, caractères Unicode non ASCII émis directement.
- Échappement identique à Python `json.dumps(ensure_ascii=False, sort_keys=True, separators=(",", ":"))`, y compris guillemets, antislash et caractères de contrôle.
- Rejeter les clés dupliquées avant construction de l'objet.
- Rejeter les champs manquants ou inconnus.
- Les champs de version, séquence et index sont des entiers JSON, jamais des booléens, flottants ou chaînes.
- Après décodage, re-sérialiser canoniquement et exiger l'égalité octet pour octet avec l'entrée.
- Base64 standard avec padding : décoder strictement puis ré-encoder et comparer exactement à l'entrée.
- SHA-256 : 64 caractères hexadécimaux minuscules.

## ORION-SYNC-BATCH v1

Objet exact :
- `format`: `ORION-SYNC-BATCH`
- `version`: entier `1`
- `batch_id`: `batch-[a-f0-9]{32}`
- `peer_device_id`: identifiant du destinataire, alphabet `[A-Za-z0-9._-]`, longueur 8–80
- `batch_index`: entier de 0 à 1 000 000
- `records`: 1 à 64 éléments, tableau trié par `id`

Chaque record possède exactement `id`, `domain`, `fingerprint`, `ormem_base64`. L'identifiant est 32 caractères hexadécimaux minuscules, le domaine appartient à KNOWLEDGE/DOCUMENT/TASK, l'empreinte est SHA-256 hexadécimale minuscule. Le contenu Base64 doit décoder en ORION portable memory record dont l'identifiant, le domaine et l'empreinte concordent.

Limite Python actuelle : 4 Mio. Le codec Kotlin doit appliquer la même limite avant et après sérialisation.

## ORION-SYNC-WIRE v1

Objet exact :
- `format`: `ORION-SYNC-WIRE`
- `version`: entier `1`
- `sender_device_id`, `sender_key_id`
- `recipient_device_id`
- `session_id`: `[A-Za-z0-9-]{16,64}`
- `sequence`: entier de 0 à 2^63−1
- `payload_sha256`: SHA-256 hex minuscule du payload BATCH exact
- `payload_base64`: Base64 canonique du BATCH
- `signature_base64`: Base64 canonique d'une signature P-256 ECDSA de 64 octets

La signature couvre les octets UTF-8 du JSON canonique contenant tous les champs sauf `signature_base64`. Le vérificateur doit vérifier l'identité épinglée, le key ID, la signature, l'empreinte, le destinataire, le BATCH et enfin le rejeu, dans cet ordre.

Limite Python actuelle : 6 Mio. La signature wire est le format brut `r || s` (32 octets chacun). Les adaptateurs de clés doivent convertir DER ↔ brut et imposer low-S. Le codec doit refuser longueur incorrecte et valeurs r/s hors intervalle ; la normalisation low-S ne doit pas modifier silencieusement une signature reçue.

## ORION-SYNC-ACK v1

Objet exact :
- `format`: `ORION-SYNC-ACK`
- `version`: entier `1`
- `sender_device_id`, `sender_key_id`
- `recipient_device_id`
- `session_id`
- `sequence`
- `batch_id`
- `batch_digest`: SHA-256 du payload BATCH exact
- `signature_base64`

La signature couvre les octets UTF-8 canoniques de tous les champs sauf `signature_base64`. Limite Python actuelle : 16 Kio. Un ACK n'autorise la suppression d'une entrée d'outbox que si son émetteur est le pair attendu, son destinataire est l'appareil local, et session, séquence, batch ID et digest correspondent exactement à l'entrée durable.

## Invariants P-256

- Courbe secp256r1 / prime256v1.
- SHA256withECDSA.
- Clés de signature distinctes des clés ECDH.
- Signature de wire : 64 octets `r || s`, big-endian, r et s strictement dans [1,n−1].
- Forme low-S : s ≤ n/2. Vérifier/refuser une signature high-S au décodage au lieu de la réécrire.
- Key ID = SHA-256 des octets X.509 SPKI de la clé publique de signature.

## Lacunes identifiées avant implémentation

1. Aucun codec Kotlin BATCH/WIRE/ACK n'a été trouvé dans `orion-core`.
2. `orion-core` ne déclare actuellement aucune bibliothèque JSON ; le choix du parseur et sa stratégie de rejet des doublons doivent être décidés avant codage.
3. Python vérifie la longueur de signature (64 octets), mais le contrôle des scalaires P-256 et de low-S doit être garanti par les adaptateurs cryptographiques et couvert par des tests explicites.
4. Les validateurs Python sont la référence de comportement, mais il faut encore des vecteurs communs positifs et négatifs exécutés par Kotlin et Python.
5. Le codec n'établit pas à lui seul la confiance du pair, la dérivation ECDH, le chiffrement AEAD, l'anti-rejeu durable, le transport HTTPS ni l'idempotence du récepteur.

## Séquence d'acceptation

1. Choisir une bibliothèque JSON JVM compatible et configurer explicitement la détection des doublons.
2. Implémenter canonical writer + strict reader et limites identiques.
3. Implémenter BATCH, WIRE et ACK comme types immuables du CORE.
4. Partager des fixtures hex/UTF-8 générées par Python, y compris Unicode, caractères de contrôle, champs manquants/inconnus, doublons, booléens, nombres hors limites, Base64 non canonique, digest altéré et signatures invalides.
5. Ajouter tests Kotlin/JVM et Python qui consomment exactement les mêmes fixtures.
6. Seulement après réussite de ces tests, raccorder l'orchestrateur et le transport Android.

## Validation

À la date de rédaction : audit statique des sources GitHub uniquement. Aucun test Python/Kotlin n'a été exécuté, aucune compilation Gradle n'a été lancée et aucun test sur appareil n'a été réalisé.
