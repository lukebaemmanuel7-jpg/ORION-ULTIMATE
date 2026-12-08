# ORION — état de sécurité de la synchronisation fédérée (2026-12-08)

## État de la branche au moment de cette note

Branche : `convergence/orion-unified-20261208`.

Le socle déjà présent comprend :
- identités d'appareil v2 avec clés distinctes de signature P-256 et d'accord ECDH ;
- clés privées Android conservées dans Android Keystore ;
- clés privées Termux chiffrées par un fournisseur logiciel local, sans garantie matérielle ;
- invitations de pairage signées et à durée limitée, avec approbation explicite ;
- registre de confiance et permissions par domaine ;
- dérivation directionnelle HKDF, enveloppes AES-GCM, compteurs anti-rejeu persistants ;
- réception chiffrée, boîte d'attente durable et accusés de réception signés/chiffrés.

La présence de ces composants ne démontre pas encore un échange bidirectionnel complet sur deux appareils réels.

## Durée des autorisations Android

Le registre Android épinglait auparavant un pair avec une expiration très lointaine et réutilisait cette même expiration pour contrôler ses permissions de synchronisation. Un consentement de synchronisation pouvait donc rester valable indéfiniment.

Correction :
- `grantSyncAccess` accepte maintenant une durée explicite ;
- durée par défaut : 90 jours ;
- durée minimale : 60 secondes ;
- durée maximale : 365 jours ;
- l'expiration effective du pair est ramenée à la plus proche de l'expiration existante et de la nouvelle échéance ;
- une nouvelle approbation explicite est nécessaire pour renouveler les droits ;
- les appels existants restent compatibles grâce à la valeur par défaut.

Cette correction utilise le champ d'expiration déjà sérialisé dans le registre chiffré ; elle ne change donc pas le format de stockage.

## Limites restantes

- L'identité Termux reste protégée par des clés logicielles, non hardware-backed.
- Les fournisseurs de clés d'intégrité et d'approbation administrateur doivent être raccordés à des secrets de production sur chaque hôte.
- Le transport HTTPS/mTLS doit être configuré et exploité par l'application ; la construction d'un serveur ne prouve pas son démarrage ni son accessibilité.
- Le parcours d'envoi Android vers Termux et les accusés de réception doivent être reliés à un orchestrateur Android durable.
- Les domaines PERSONAL, CONVERSATION et SYSTEM restent exclus des permissions de synchronisation actuelles.
- Les tests instrumentés Android, tests Python, compilation et scénarios bout en bout doivent être exécutés avant toute validation.

## Commits de cette correction

- `7284f57` — expiration bornée des droits de synchronisation Android.
- `138adea` — exposition de la durée dans le service d'identité.
- `58b536a` — test instrumenté de l'expiration finie.

Aucun test n'est déclaré exécuté dans cette note.


## Journal Android durable — intégration complémentaire

Un adaptateur Android du journal CORE a été ajouté :

- `android-app/app/src/main/java/com/orion/assistant/core/AndroidKeystoreSyncJournalStore.kt`
- implémente `OrionSyncJournalStore` ;
- stocke uniquement les métadonnées de lots (identifiants, empreintes, éléments, état et tentatives), jamais les charges utiles mémoire ;
- chiffre le snapshot par AES-256-GCM avec une clé Android Keystore ;
- utilise `AtomicFile` et synchronise le flux avant validation ;
- authentifie l'enveloppe avec un identifiant de format comme AAD ;
- refuse un journal absent si la clé existe déjà, afin de ne pas repartir silencieusement d'une file vide ;
- valide strictement les champs et les tailles au chargement ;
- sérialise les accès entre instances du store dans le même processus.

Le service `AndroidOrionFederationIdentityService` expose maintenant `syncJournal()`, qui construit le journal CORE avec cet adaptateur chiffré.

Un test instrumenté a été ajouté dans
`android-app/app/src/androidTest/java/com/orion/assistant/AndroidKeystoreSyncJournalStoreTest.kt`.
Il vérifie la persistance entre instances, l'absence d'identifiants et d'empreintes en clair dans le fichier, la restauration d'un état IN_FLIGHT, l'accusé exact et le retrait après ACK.

### Limites

- Le journal CORE et son stockage Android sont raccordés au service d'identité, mais l'interface utilisateur et le worker Android de livraison ne consomment pas encore cette file.
- Le store est chiffré au repos ; il ne stocke pas les charges utiles. Celles-ci doivent rester dans le stockage mémoire chiffré existant et être reconstruites/vérifiées à partir du digest au moment de l'envoi.
- La synchronisation entre processus distincts n'est pas garantie par le verrou JVM ; l'application doit avoir un seul propriétaire du journal ou ajouter un verrou interprocessus.
- Le test instrumenté est ajouté mais non exécuté. Aucun build Android n'a été lancé.
