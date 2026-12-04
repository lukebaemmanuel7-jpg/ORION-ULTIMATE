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

## Résultat CI du lot DATA

Le workflow `47283793280` a terminé avec succès pour le commit `3fdedc1001ccc120b741d834d0f8e058eba33d0d` :
- 17 tests Python de synchronisation : réussis ;
- tests unitaires JVM : réussis ;
- assemblage APK Debug : réussi ;
- vérification de présence de l'APK : réussie ;
- téléversement des rapports et de l'APK : réussi.

Ce résultat compile et teste les modifications DATA présentes dans ce commit. Il ne constitue pas un test Android instrumenté ni une validation sur appareil physique.

## Extension — mémoire structurée via le CORE

Le lot suivant ajoute `memory.search` et `memory.remember` au registre de capacités :
- la recherche interroge le dépôt de mémoire structuré chiffré ;
- l'écriture utilise le port `OrionStructuredMemoryWriter` raccordé à `AndroidEncryptedOrionMemoryRepository` ;
- toute écriture persistante requiert `WRITE_MEMORY` et une confirmation explicite ;
- les relations `NEW`, `DUPLICATE` et `CONTRADICTION`, ainsi que les identifiants de faits conflictuels, sont renvoyés au CORE.

Fichiers supplémentaires :
- `android-app/app/src/main/java/com/orion/assistant/core/OrionMemoryCapabilities.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionMemoryCapabilitiesTest.kt`
- `android-app/app/src/main/java/com/orion/assistant/AndroidEncryptedOrionMemoryRepository.kt`
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`

La CI de ce lot est déclenchée séparément ; son résultat doit être vérifié avant de considérer ces nouvelles capacités comme testées.


## Extension — migration non destructive et tests Keystore sur appareil

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`

### Correctifs réalisés

- Les journaux legacy des connaissances, de l'historique et de la mémoire structurée reçoivent désormais une copie de récupération préalable **chiffrée**, protégée par AES-GCM et authentifiée avec le contexte du journal.
- La copie est relue et comparée octet par octet à la source avant de poursuivre.
- Après écriture du journal chiffré, le dépôt le déchiffre à nouveau et vérifie l'égalité logique avec les données migrées.
- L'ancien fichier en clair n'est supprimé qu'après la réussite de ces vérifications.
- En cas d'échec de copie, de chiffrement ou de vérification, la migration s'arrête et conserve la source legacy.
- Les copies de récupération portent le suffixe `.pre-encryption.bak.enc` ; elles ne réintroduisent donc pas un second stockage persistant en clair.

### Validation Android ajoutée

- Ajout d'un test instrumenté Android vérifiant la migration des connaissances et de l'historique, les copies de récupération chiffrées, l'absence de texte sensible dans les fichiers chiffrés et l'échec fermé après altération d'un journal.
- Ajout des dépendances AndroidX Test.
- La CI compile maintenant aussi `:android-app:app:assembleDebugAndroidTest` afin de détecter les erreurs de compilation des tests instrumentés.
- Ces tests instrumentés ne sont pas exécutés par le runner Linux standard : leur exécution effective reste à faire sur un appareil Android ou un émulateur.

### Commits de ce lot

- `a36b968b9f11eda91c74678ff0c59099039a097c` — copies préalables et vérification de migration DATA.
- `e2789395ab38f34fce97f36a09dad8009a9b61ac` — migration mémoire structurée vérifiable.
- `c705b76aa4177ea578d38aef475c89a7bfd71ba8` — dépendances des tests Android.
- `c8c39c9bd1609d83e1f56e1a934a2896da3952b0` — tests instrumentés Keystore.
- `b73543f2c9b43a0275bbc030eac6b10da21ae9e1` — compilation des tests Android dans la CI.
- `8fb49cba31894e11f4233a0756a1652f676c8219` et `dfca08fb719cf10ee7b452465b7f8390878ac9ab` — chiffrement des copies de récupération.
- `4f0dd1917e7448e05ef1e9229261a2f1967de756` — assertions sur les copies chiffrées.

### État exact

- Implémentation : réalisée pour les migrations des journaux Android ciblés.
- Tests instrumentés : ajoutés, compilation CI en attente au moment de ce journal ; exécution Keystore réelle non encore effectuée.
- Sauvegarde portable inter-appareils : toujours incomplète. L'archive générique peut transporter les fichiers, mais les journaux chiffrés par une clé Android Keystore restent liés à l'installation source. Il faut ajouter l'export/import logique qui déchiffre côté source puis rechiffre côté appareil destinataire.
- Préférences : les préférences Android restantes (`interface`, `termux_auto_start`) sont des paramètres locaux non sensibles ; leur migration vers un stockage chiffré unifié n'est pas encore implémentée.
- Les validations sur Infinix X6725 restent à effectuer.

## Migration et tests instrumentés

La migration conserve désormais une copie de récupération chiffrée avec la même clé Keystore et le même contexte AAD que le journal concerné (`*.pre-encryption.bak.enc`). La copie est vérifiée avant suppression du fichier legacy ; aucun duplicata de récupération en clair n'est conservé par cette implémentation.

Tests instrumentés Android ajoutés :
- migration des journaux de connaissances et d'historique ;
- vérification que les journaux et copies de récupération ne contiennent pas les textes en clair ;
- migration des deux anciens formats mémoire ;
- détection d'altération du ciphertext des connaissances, de l'historique et de la mémoire.

Le workflow construit maintenant l'APK de tests instrumentés et exécute ces tests sur un émulateur Android API 35 via Android Emulator Runner. Cela validera le Keystore sur émulateur ; cela ne remplace pas un test sur l'Infinix réel.
