# Journal de développement — chiffrement du DATA Android

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`  
Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`

## Objectif

Éliminer les écritures en clair de la base de connaissances et de l'historique conversationnel utilisés par l'application Android, tout en conservant une migration prudente des anciens journaux.

## Modifications

- Ajout de `AndroidEncryptedOrionDataRepository`.
- Chiffrement AES-256-GCM avec clé non exportable Android Keystore.
- Nonce aléatoire par écriture et AAD distinct pour les journaux de connaissances et d'historique, empêchant leur substitution.
- Écriture temporaire, synchronisation du fichier et remplacement atomique lorsque disponible.
- Lecture stricte : un enregistrement malformé provoque un échec explicite au lieu d'être ignoré.
- Migration des anciens fichiers TSV/Base64 des connaissances et de l'historique : écriture chiffrée durable d'abord, suppression de l'ancien fichier en clair ensuite.
- `MainActivity` utilise désormais ce dépôt pour la recherche, l'enregistrement des connaissances, l'historique, l'import de documents textuels, l'affichage et l'effacement.
- La page mémoire affiche les faits de `AndroidEncryptedOrionMemoryRepository` plutôt que l'ancien fichier mémoire TSV.
- Ajout du rechargement des dépôts chiffrés après restauration DATA.
- Migration de l'ancien `memory/memory.tsv` vers la mémoire structurée chiffrée ; un ancien journal malformé bloque la migration sans être supprimé.

## Fichiers

- `android-app/app/src/main/java/com/orion/assistant/AndroidEncryptedOrionDataRepository.kt` (nouveau)
- `android-app/app/src/main/java/com/orion/assistant/AndroidEncryptedOrionMemoryRepository.kt`
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`
- `docs/development/DEVLOG_2026-12-04_ENCRYPTED_DATA.md` (journal)

## Limites et précautions

- Le chiffrement Keystore est lié à l'installation/appareil. Copier directement les fichiers `*.enc` dans une archive ne rend pas ces journaux déchiffrables sur un autre appareil.
- L'archive DATA actuelle chiffre l'enveloppe avec une phrase secrète, mais le reconditionnement portable des journaux déjà chiffrés par Keystore reste à concevoir. Ne pas présenter la restauration inter-appareils comme validée.
- Les migrations ne sont pas encore validées sur un appareil Android réel.
- Une perte ou invalidation de la clé Keystore provoquera un échec de déchiffrement ; un parcours de récupération guidé et une rotation de clé restent à construire.
- Aucun test instrumenté Android ne prouve encore le comportement réel du Keystore sur l'Infinix.

## Validation

Le workflow CI du commit `3fdedc1001ccc120b741d834d0f8e058eba33d0d` est en cours : les tests Python de synchronisation ont réussi ; les tests JVM et la compilation Android restent en cours au moment du journal.
