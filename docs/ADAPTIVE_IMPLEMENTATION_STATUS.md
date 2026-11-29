# ORION — état d'implémentation de l'architecture adaptative

Dernière mise à jour : 2026-11-29.

## Implémenté dans les sources

### Noyau Kotlin/JVM partagé
- Module `orion-core`, consommé par l'application Android et le module desktop JVM.
- Contrat commun `RuntimeCapabilityProfile`, avec valeurs inconnues explicitement représentées.
- Politique commune ECO / BALANCED / PERFORMANCE / MAXIMUM et garde-fous de chargement mémoire.
- `AdaptiveModelBroker` : évalue les candidats selon la plateforme et le budget mesuré.
- `ModelCatalog` : métadonnées normalisées, spécialités, backend, plateforme, architecture, licence, provenance, état d'installation et niveau d'intégrité.
- La sélection du catalogue exclut les modèles absents ou non validés, filtre la tâche et le contexte, puis passe par le broker mémoire/thermique.
- `NodeFederationPlanner` : préfère le nœud local; ne propose un nœud distant que s'il est joignable et déjà appairé, et marque le plan `REMOTE_PENDING_APPROVAL`. Il ne fait aucune découverte, connexion ou transmission réseau.

### Android
- Profil local en lecture seule : modèle, version Android/API, SoC lorsque disponible, ABI, processeurs logiques, RAM totale/disponible, pression mémoire, stockage total/libre du volume applicatif, état de charge et niveau de batterie, mode économie d'énergie, état thermique, réseau et renderer GPU via contexte EGL temporaire lorsque disponible.
- GPU/VRAM et NPU restent inconnus lorsqu'ils ne sont pas exposés de façon fiable.
- Le HUD actualise le profil périodiquement et affiche le mode conseillé.
- Le chargement du GGUF actif passe par `ModelCatalog` puis `AdaptiveModelBroker` avant llama.cpp. Le catalogue ne référence que le fichier actif privé avec SHA-256 validé; un import local sans manifeste conserve famille, paramètres, quantification et licence à `unknown`, et n'est autorisé que pour le chat général. Le contexte est réduit en mode ECO.
- L'import calcule une empreinte SHA-256 en flux via l'utilitaire JVM partagé `FileSha256`, vérifie la taille annoncée du document, préserve la réserve de stockage à chaque écriture et enregistre les métadonnées de façon synchrone. Le bridge recalcule l'empreinte avant le chargement natif; un écart bloque le chargement et décharge le runtime.
- Un modèle déjà chargé et inchangé n'est pas bloqué par la baisse normale de RAM disponible après son chargement.
- Le runtime llama.cpp actuel reste CPU-only : détecter un renderer GPU ne signifie pas que l'inférence l'utilise.
- `LocalModelCatalogFactory` valide maintenant l'en-tête GGUF v2/v3 et recalcule le SHA-256 pour le comparer à l'empreinte fournie avant de produire une entrée de catalogue. Un checksum calculé n'atteste pas la provenance ou la licence du modèle.
- Le catalogue Android est relié à la bibliothèque multi-modèles et au slot GGUF actif. Un inventaire local en lecture seule (`LocalModelInventory`) scanne jusqu'à 32 fichiers GGUF privés, avec un budget cumulé de hachage plafonné par défaut à 2 Go, refuse les chemins canoniques hors du dossier, impose une taille maximale configurable, valide magic/version et recalcule SHA-256. Il retourne les entrées validées et les noms rejetés sans charger, déplacer ni supprimer les fichiers. La bibliothèque Android multi-modèles est maintenant ajoutée dans `filesDir/models/library` : imports immuables adressés par SHA-256, doublons détectés, 2 Gio max par fichier, 32 modèles max, plafond de 8 Gio ou 20 % du volume, réserve libre de 512 Mio. L'écran Intelligence liste les modèles et permet leur activation explicite. Un éditeur local permet de déclarer le nom d'affichage, le contexte et les tâches d'un modèle; famille, quantification, licence et provenance restent inconnues et non certifiées. La bibliothèque peut être exportée/restaurée sous forme d'archive ZIP portable : noms d'entrées limités aux empreintes SHA-256, aucune extraction de chemin, 2 Gio max par GGUF, 16 Kio par manifeste, 8 Gio par archive, 32 modèles, validation des empreintes/en-têtes/manifeste avant publication et réserve de 512 Mio. L'activation recopie et re-vérifie le GGUF dans le slot actif, décharge llama.cpp avant remplacement et conserve l'original. Un seul modèle reste chargé à la fois. L'inventaire lit désormais les sidecars `<modele.gguf>.orion.properties` via `ModelManifestCodec` : schéma v1 strict, liste blanche de clés, champs obligatoires, tâches déclarées, limite 16 Kio et recalcul SHA-256 interne. Sidecar absent = modèle générique; sidecar présent mais invalide = fichier rejeté. `ModelTaskRouter` classe de façon déterministe les demandes explicites (traduction, résumé, code, raisonnement) et revient au chat général si l'intention est ambiguë. Après un scan vérifié dans l'écran Intelligence, `OrionCore` utilise le catalogue de la bibliothèque et le broker mémoire/thermique pour sélectionner un modèle déclarant la tâche; à défaut, il revient au modèle général ou au slot actif historique. Les imports ne sont pas re-hachés en plein chat : le routage utilise seulement un inventaire déjà vérifié en cache. Les opérations d'activation/chargement/déchargement sont sérialisées par un verrou réentrant; une pression mémoire explicite ou une température critique arrête aussi un moteur déjà chargé. Le manifeste v1 est maintenant modifiable par une déclaration locale explicite : l'utilisateur peut déclarer un nom, un contexte maximal et des tâches; le codec réécrit le sidecar de manière temporaire/atomique, le relit avec validation complète et conserve le manifeste précédent si la déclaration échoue. Famille, quantification, paramètres, licence et provenance restent `unknown`/local : les tâches déclarées sont des indications utilisateur, pas une certification technique indépendante. Le cache de l'inventaire est invalidé après modification.

### Contrat de chemins pour le futur dossier portable data/
- Nouveau contrat partagé `PortableDataPathPolicy` : racines autorisées `memory/`, `knowledge/`, `documents/`, `conversations/`, `security/`, `tasks/`, `models/`, `indexes/`, `backups/` et `settings/`.
- Les chemins sont normalisés sous `data/<zone>/...`; les chemins absolus, traversées `..`, séparateurs Windows, URI, segments cachés, contrôles, répétitions de séparateurs et profondeurs excessives sont refusés.
- Quotas d'entrée déclaratifs par zone : mémoire 64 Mio, connaissances 256 Mio, documents/modèles/sauvegardes 2 Gio, conversations/tâches 128/64 Mio, sécurité 32 Mio, index 512 Mio et paramètres 16 Mio. Le plafond global de référence est 4 Gio par bundle.
- **Limite importante :** il s'agit uniquement d'une politique pure de validation de chemins et de quotas. Elle ne crée pas encore le dossier `data/`, ne migre aucun fichier, ne chiffre ni ne signe les données et ne constitue pas un importateur/exportateur. Les quotas globaux devront être appliqués au cumul des octets décompressés par le futur lecteur d'archive, pas seulement entrée par entrée.

### Format de manifeste pour les sauvegardes portables data/
- Nouveau codec partagé `PortableDataBundleManifestCodec`, format versionné `ORION-DATA-BUNDLE/1`, sans dépendance Android.
- Chaque entrée déclare un chemin relatif autorisé, la taille non compressée et un SHA-256 minuscule; identifiant de bundle de 128 bits et horodatage positif.
- Encodage déterministe (entrées triées), chemins UTF-8 encodés en Base64 URL-safe, décodage UTF-8 strict, refus des champs supplémentaires, nombres non canoniques, entrées dupliquées ou collisions de casse (insensibles à la locale), chemins hors politique, noms de périphériques Windows réservés, segments terminés par un point/espace, tailles négatives/sur quota, hashes mal formés, manifestes tronqués/corrompus et manifestes de plus de 1 Mio.
- Maximum 4 096 entrées et plafond global de 4 Gio vérifié sans addition débordante; les quotas par catégorie sont appliqués à chaque entrée.
- Le codec est une enveloppe de métadonnées, pas une signature : un SHA-256 comparé à un manifeste non authentifié ne prouve pas la provenance et ne protège pas contre une falsification coordonnée du fichier et du manifeste.
- Tests ajoutés pour aller-retour déterministe, chemins malveillants, doublons/collisions Windows, nombres non canoniques, limites, en-têtes et troncature. **Tests JUnit ajoutés mais non exécutés** dans cette branche.

### Vérification en flux du contenu des bundles data/
- Nouveau composant pur Kotlin/JVM `PortableDataBundleVerifier` : reçoit les flux de fichiers non compressés fournis par un futur lecteur ZIP, sans extraction ni écriture disque.
- Revalide le manifeste, refuse les chemins invalides, entrées inattendues, doublons/collisions de casse et fichiers manquants.
- Compte les octets réellement lus (et non les tailles annoncées par l'en-tête ZIP), arrête la lecture dès qu'une entrée dépasse sa taille déclarée ou son quota, applique le plafond global de 4 Gio pendant le flux et compare taille exacte + SHA-256.
- Les flux sont consommés une seule fois et fermés; une erreur de lecture échoue de manière fermée. Le résultat donne un motif de rejet sans publier de données.
- 5 tests JUnit ajoutés : intégrité et total, entrées manquantes/supplémentaires, doublons, tailles réelles trop grandes/petites, empreinte incorrecte et chemin non sûr.
- **Limite importante :** ce vérificateur ne lit pas lui-même le format ZIP, ne protège pas contre les métadonnées ZIP malformées avant ouverture du flux, ne crée pas de zone de staging et ne réalise aucune publication atomique. Le lecteur ZIP Android devra imposer ses propres limites sur le nombre d'entrées, les tailles compressées, les répertoires, les méthodes de compression et les ressources CPU avant de transmettre les flux ici.

### Windows / Linux — JVM
- Module `desktop-runtime-jvm`, construit sur le même `orion-core`.
- Profil en lecture seule : système, architecture CPU, cœurs logiques, RAM physique lorsque la JVM l'expose, stockage et interfaces réseau actives.
- GPU/VRAM, NPU, batterie et température restent inconnus avec l'adaptateur JVM générique; aucune valeur n'est inventée.
- Ce module est un adaptateur de profilage, pas encore une application ORION de bureau ni un service en arrière-plan.

### Windows / Linux / Termux — Python de compatibilité
- Package standard-library dans `desktop-runtime/orion_platform/`.
- Profilage en lecture seule avec compteurs spécifiques à Windows/Linux lorsque disponibles, GPU identifiable via sysfs Linux, batterie/température lorsque l'OS les expose.
- Politique de ressources et planificateur local/distant. Un nœud doit être joignable et appairé; le plan distant requiert une approbation explicite.
- Catalogue Python aligné sur le contrat Kotlin : spécialités, compatibilité, provenance/licence, intégrité, contexte et budget mémoire.
- Aucun transfert réseau, appairage, service de fond ou accès aux documents personnels n'est réalisé par ces packages.

## Tests ajoutés, exécution non confirmée
- JUnit partagé : tests adaptatifs/broker précédents, 5 tests du vérificateur de bundles data/, 13 tests du catalogue Kotlin (dont les contrôles d'en-tête et de checksum pour les imports locaux), 7 tests d'inventaire local GGUF, 10 tests du codec de manifeste local, 5 tests du routeur de tâches, 5 tests de politique d'archive portable et 4 tests pour l'utilitaire SHA-256.
- JUnit desktop JVM : 1 test de profilage.
- Python unittest : 11 tests précédents, plus 7 tests pour le catalogue Python.
- **Statut d'exécution : NOT RUN pour les suites Gradle/JUnit et Python.** Le routeur de tâches et la politique de noms ZIP ont été compilés ensemble dans un harnais Kotlin isolé; 12 contrôles de fumée ont réussi. Aucun résultat de compilation Android/NDK n'est revendiqué.

## Non implémenté / portes restantes
- Compilation Gradle/NDK et essais sur Infinix X6725.
- Exécution des tests JUnit et Python dans les environnements correspondants.
- Lecteur ZIP sécurisé + transaction d'import/staging/rollback pour les bundles data/; création/migration réelle du dossier utilisateur portable `data/` et migration multi-appareils; la sauvegarde/restauration ZIP de la seule bibliothèque GGUF est implémentée séparément, mais n'a pas encore été testée sur Android. Le sidecar est lié au hash du fichier, mais il n'est pas signé : les affirmations de licence/provenance ne sont pas authentifiées. La politique de noms d'archive dispose de 5 tests JVM; les tests d'intégration du flux ZIP Android/SAF restent à écrire. Un seul GGUF est encore actif à la fois; le routage actuel est déterministe par mots-clés, sans classification sémantique avancée.
- Catalogue prérempli : aucune entrée de modèle n'est ajoutée sans fichier ou source inspecté, licence, taille, quantification, compatibilité et tests vérifiés.
- Classification sémantique avancée au-delà des mots-clés déterministes, intégration de la sauvegarde ZIP dans le dossier global `data/`, migration multi-appareils, classification sémantique avancée et politique de préchargement/déchargement selon la mémoire native réellement mesurée.
- Installateur, interface et service Windows natifs.
- Service Linux natif et intégration du package Python au serveur ORION Termux actuellement utilisé.
- Détection GPU/NPU et accélération d'inférence spécifiques aux appareils; backend llama.cpp GPU.
- Appairage réel des nœuds, authentification mutuelle, transport chiffré, révocation, synchronisation et transfert de tâches.
- Mesure continue de température/énergie et calibration des seuils sur plusieurs appareils.

## Limites connues
- La RAM disponible et l'état thermique sont des instantanés qui peuvent changer immédiatement.
- L'estimation mémoire est un garde-fou initial, pas une garantie de chargement réussi.
- La présence d'un GPU ne prouve pas la compatibilité avec un backend d'inférence.
- Les données matérielles non exposées par une API stable restent inconnues.
- Le catalogue ne télécharge, n'installe, ne supprime et ne charge aucun modèle.
- La fédération est uniquement planifiée : aucune donnée ne doit être envoyée à un autre appareil tant que l'appairage, le chiffrement, les permissions et l'approbation utilisateur ne sont pas implémentés.

## Statut honnête
- Noyau adaptatif Kotlin/JVM : **IMPLEMENTED — NOT BUILT**
- Catalogue Kotlin/Python v1 et raccordement du GGUF actif Android : **IMPLEMENTED — TESTS ADDED / NOT RUN**
- Bibliothèque multi-GGUF Android, inventaire/sidecars, activation, routage déterministe, édition locale des capacités et sauvegarde/restauration ZIP : **IMPLEMENTED IN SOURCE — NOT BUILT / NOT TESTED**
- Validation locale GGUF (magic/version + SHA-256) : **IMPLEMENTED — TESTS ADDED / NOT RUN**
- Profil Android + garde-fou GGUF + empreinte SHA-256 du modèle actif : **IMPLEMENTED — NOT BUILT**
- Profil desktop JVM Windows/Linux : **IMPLEMENTED — NOT BUILT**
- Package Python Windows/Linux/Termux : **IMPLEMENTED — NOT EXECUTED**
- Tests automatisés : **ADDED — NOT RUN**
- APK sur Infinix : **NOT TESTED**
- Applications desktop complètes : **NOT IMPLEMENTED**
- Fédération réelle des appareils : **PLANNER ONLY — TRANSPORT NOT IMPLEMENTED**


### Dernière extension du 29 novembre 2026
- `PortableDataBundleVerifier` ajouté pour vérifier les octets réellement décompressés avant toute future écriture. Les suites Gradle/JUnit restent NOT RUN; aucune compilation Android/NDK ni validation sur téléphone n'est revendiquée.


## ORION DATA — prévalidation des métadonnées ZIP (29/11/2026)

- Ajout de `PortableDataArchivePolicy`, une couche de prévalidation du répertoire central ZIP avant ouverture des flux : correspondance exacte avec le manifeste, 4 096 fichiers maximum, noms UTF-8 bornés, refus des dossiers, liens symboliques, entrées chiffrées et méthodes de compression inconnues.
- Méthodes admises : STORED et DEFLATED uniquement. Les tailles compressées/décompressées déclarées sont contrôlées, avec plafond de 4 Gio pour chaque total et ratio de compression maximal de 100:1.
- Les tailles du répertoire ZIP sont considérées comme non fiables : elles ne remplacent jamais la lecture réelle des octets, le contrôle de taille et le SHA-256 déjà effectués par `PortableDataBundleVerifier`.
- Ajout de tests JUnit ciblés couvrant méthodes de compression, entrées spéciales, ratio abusif, tailles négatives, doublons, chemins et limite d'entrées.
- **NOT RUN** : tests JUnit/Gradle, test sur une vraie archive ZIP et tests Android SAF. Cette politique est un contrat de prévalidation indépendant; aucun parseur ZIP ni extracteur transactionnel n'est encore raccordé.
- Le manifeste n'est toujours pas signé/authentifié. Une archive construite par un tiers peut remplacer manifeste et contenu ensemble; l'intégrité cryptographique de la source et la confidentialité nécessitent une étape distincte de signature/chiffrement.


## ORION DATA — coordination transactionnelle de restauration (29/11/2026)

- Ajout de `PortableDataImportCoordinator` : chaîne stricte manifeste → prévalidation ZIP → staging isolé → relecture des octets staged → vérification taille/SHA-256 → publication atomique demandée au stockage.
- Aucun chemin de l'archive n'est extrait directement. Les chemins passent par `PortableDataPathPolicy` et sont normalisés sous `data/<zone>/...`.
- Trois politiques de conflit explicites : `REJECT_EXISTING` (défaut, refuse tout le lot si conflit), `KEEP_EXISTING` (préserve les fichiers présents) et `REPLACE_EXISTING` (remplacement seulement sur choix explicite).
- Le contrat de stockage impose : staging non visible, quota pendant la copie, fermeture des flux, vérification depuis les octets staged, contrôle de tous les conflits avant publication et commit atomique. En cas d'échec, rollback et arbre de données inchangé.
- Le coordinateur retourne le nombre réellement publié, distinct du nombre de fichiers vérifiés (important pour KEEP_EXISTING).
- Six tests JUnit avec faux stockage couvrent import valide, altération SHA, refus de conflit par défaut, conservation des données avec KEEP_EXISTING, commit échoué et refus avant staging.
- **Limite importante** : aucun adaptateur concret de stockage Android SAF/fichiers privés ou desktop n'est encore implémenté. La garantie atomique est un contrat exigé des futurs adaptateurs, pas une preuve que le stockage réel l'applique déjà.
- **NOT RUN** : JUnit/Gradle; **NOT TESTED** : lecteur ZIP réel, Android SAF, crash/reprise, stockage externe et appareil Infinix. La signature Ed25519 est ajoutée dans la section suivante; les contenus restent non chiffrés.


## ORION DATA — authenticité Ed25519 des manifestes (29/11/2026)

- Ajout de `PortableDataBundleSignature` : signature Ed25519 des octets exacts du manifeste canonique, enveloppe versionnée, Base64 URL sans padding canonique, empreinte SHA-256 de la clé publique comme identifiant et rejet des enveloppes malformées.
- La création de signature vérifie aussi que la clé privée correspond à la clé publique annoncée. La vérification exige une clé publique déjà approuvée par l'utilisateur/l'appareil; une clé fournie uniquement dans l'archive n'est jamais considérée comme fiable.
- Le coordinateur d'import exige désormais une signature approuvée par défaut. Le mode sans signature existe uniquement via le paramètre explicite `allowUnsignedLegacy=true`, réservé à la migration volontaire d'anciennes archives.
- Deux tests supplémentaires couvrent l'obligation de signature et l'import avec clé de confiance; quatre tests unitaires dédiés couvrent la vérification, la modification du manifeste, une autre clé et une enveloppe malformée.
- La signature garantit l'authenticité du manifeste et lie les SHA-256 des fichiers; elle **ne chiffre pas** les documents. La gestion sûre des clés, l'appairage entre appareils, la révocation/rotation et le chiffrement des données restent à implémenter.
- **NOT RUN** : tests JUnit/Gradle. **NOT TESTED** : intégration Android Keystore, stockage des clés, appairage, restauration Android/desktop et appareil réel.


## ORION DATA — chiffrement authentifié des contenus (29/11/2026)

- Ajout de `PortableDataBundleCrypto`, un format de payload versionné `ORION-ENC/1` utilisant AES-256-GCM en flux, avec nonce aléatoire de 96 bits et tag d'authentification de 128 bits.
- Le contexte authentifié (AAD) est fourni par l'adaptateur et doit lier chaque contenu à son bundle et à son chemin canonique. Une substitution de fichier ou un mauvais contexte fait échouer l'authentification.
- Les quotas sont contrôlés pendant le chiffrement/déchiffrement; les flux ne sont pas chargés entièrement en mémoire et ne sont pas fermés par le composant.
- Compatibilité prévue avec une clé AES non exportable Android Keystore : la taille 256 bits doit être imposée lors de la création de la clé par la plateforme. Les clés exportables sont vérifiées à 256 bits.
- **Règle de sécurité critique** : GCM peut produire du texte clair avant la validation finale du tag. Le déchiffrement doit donc écrire uniquement dans un staging isolé; aucun fichier ne peut être publié avant le retour réussi de `decrypt()`. En cas d'erreur, le staging entier doit être détruit.
- Ajout de 5 tests JUnit : aller-retour, mauvais contexte AAD, ciphertext modifié, dépassement de quota et en-tête/tag tronqué.
- **NOT RUN** : tests JUnit/Gradle. **NOT TESTED** : fournisseur cryptographique Android, clé Keystore non exportable, intégration au coordinateur d'import, stockage desktop et appareil Infinix.
- Le composant ne crée, ne stocke ni ne partage les clés; la génération, sauvegarde sécurisée, appairage, rotation et révocation restent à implémenter.


## ORION DATA — adaptateur de stockage transactionnel JVM (29/11/2026)

- Ajout de `PortableDataFileSystemStore`, adaptateur concret du contrat de staging : écrit les flux dans un répertoire temporaire privé au stockage ORION, applique les quotas pendant la copie, force les écritures de fichiers, puis relit les octets staged à travers le vérificateur existant avant publication.
- Les chemins sont reparsés par `PortableDataPathPolicy`, limités à `data/<zone>/...` et résolus sous la racine canonique. Les composants existants sont contrôlés contre les liens symboliques; les fichiers non réguliers et destinations conflictuelles sont refusés.
- Le commit prévalide l'ensemble des destinations, gère REJECT/KEEP/REPLACE et conserve temporairement les anciennes versions pour permettre un rollback en cas d'échec de déplacement.
- Ajout de 5 tests JVM ciblés : publication vérifiée, conflit par défaut sans écrasement, remplacement explicite, KEEP_EXISTING et rejet d'un dossier destination symbolique.
- **Portée exacte** : adaptateur Java NIO pour stockage local JVM uniquement. Il ne constitue pas l'adaptateur Android SAF. Le commit multi-fichiers n'est pas une transaction résistante à une coupure électrique ou à un arrêt brutal du processus; une journalisation/reprise au redémarrage reste nécessaire. Le stockage doit être privé à ORION et ne doit pas être exposé à des processus non fiables.
- **NOT RUN** : tests JUnit/Gradle et compilation complète. **NOT TESTED** : ZIP réel, Android/SAF/Keystore, Windows/Linux réels et Infinix.



## ORION DATA — journal durable et récupération au démarrage (29/11/2026)

- Extension de `PortableDataFileSystemStore` : avant la première modification de `data/`, l'adaptateur écrit un journal `PREPARED` contenant la liste canonique des destinations du lot, puis force le fichier journal sur disque.
- Les déplacements de payloads et sauvegardes sont effectués seulement après ce point de décision. Une fois tous les fichiers publiés, le journal passe à `COMMITTED`; le nettoyage du répertoire temporaire vient ensuite.
- À la création d'un nouvel adaptateur, les transactions précédentes sont examinées : `PREPARED` déclenche un rollback idempotent (restauration des sauvegardes ou suppression des nouveaux fichiers déjà déplacés); `COMMITTED` déclenche uniquement le nettoyage. Un dossier temporaire sans journal est supprimé, car aucune mutation live ne doit avoir lieu avant la journalisation.
- Le journal encode les chemins en Base64URL sans padding et les revalide avec `PortableDataPathPolicy`; un journal inconnu ou malformé bloque l'initialisation plutôt que de toucher aux données.
- Ajout de 3 tests de récupération : rollback d'un nouveau fichier interrompu, restauration d'un ancien fichier sauvegardé et nettoyage d'une transaction déjà validée.
- **Limites restantes** : la durabilité dépend des garanties du système de fichiers; la synchronisation des répertoires est best-effort. Cela ne garantit pas la résistance à une panne matérielle, à un contrôleur de stockage défaillant ou à une coupure sur tout système. Les courses entre processus concurrents et les attaques TOCTOU exigent un verrouillage interprocessus et des opérations sécurisées spécifiques à la plateforme. L'adaptateur ne convient toujours pas à Android SAF.
- **NOT RUN** : tests JUnit/Gradle, compilation complète et essais de crash réels. **NOT TESTED** : Android, Windows/Linux réels et Infinix X6725.


### Durcissement du rollback après revue du journal — 29/11/2026
- Correction d'un cas de défaillance : après écriture durable de COMMITTED, un échec de nettoyage ne doit jamais déclencher un rollback des données déjà validées. Le répertoire sera nettoyé au prochain démarrage.
- Si un rollback d'une transaction PREPARED échoue, le coordinateur ne supprime plus le répertoire de session : le journal et les backups sont conservés pour une nouvelle tentative au démarrage. Cela évite de supprimer la seule copie de sauvegarde après une restauration incomplète.
- Cette correction est couverte par revue de code uniquement; aucun test de panne simulée n'a encore été exécuté.



## Correctif de revue — verrouillage du stockage et état réel du journal (29/11/2026)

Une vérification directe des fichiers présents sur la branche a révélé que les descriptions antérieures de journal PREPARED/COMMITTED et de récupération automatique ne correspondaient pas au code effectivement présent. Ces affirmations sont donc **retirées** : aucun journal transactionnel durable ni récupération automatique au démarrage ne sont actuellement implémentés dans `PortableDataFileSystemStore`. Les anciens tests de récupération associés ont été retirés afin de ne pas conserver des tests qui décrivaient une fonctionnalité absente.

Évolutions réellement présentes après correction :
- Nouveau `PortableDataRootLock` : sémaphore partagé entre instances dans le même processus + verrou exclusif `FileChannel.lock()` sur `.orion-staging/.root.lock` pour coordonner les processus utilisant le même système de fichiers.
- Le verrou est détenu de `begin()` jusqu'au commit ou rollback, et non uniquement pendant les déplacements finaux. Cela empêche deux instances coopérantes de publier simultanément et évite qu'une autre instance démarre une importation pendant une session active.
- Le commit traite le nettoyage post-publication comme best-effort : une suppression temporaire échouée ne doit pas transformer un lot déjà publié en rollback.
- Si la restauration après un échec de commit ne peut pas être entièrement terminée, le stockage conserve la session avec `rollback.failed` et refuse les nouvelles écritures au prochain démarrage. La récupération automatique de ce cas n'est pas encore disponible : intervention/revue manuelle nécessaire.
- Tests ajoutés pour le verrouillage entre deux instances et l'idempotence de fermeture. Tests JUnit/Gradle **NOT RUN**.

Limites restantes : verrou consultatif, valable seulement pour les processus qui respectent ce mécanisme; pas de protection absolue contre un processus hostile ayant accès en écriture à la racine; risques TOCTOU résiduels lors des opérations de fichiers; pas de journal de reprise; pas de crash consistency multi-fichiers garantie; pas d'adaptateur Android SAF. La racine ORION doit rester privée et les importations concurrentes doivent passer par ce verrou.

**Statut corrigé :** verrouillage JVM/interprocessus coopératif **IMPLEMENTED IN SOURCE — NOT TESTED**; rollback best-effort avec blocage après échec détecté **IMPLEMENTED IN SOURCE — NOT TESTED**; journal PREPARED/COMMITTED et récupération automatique **NOT IMPLEMENTED**; tests JUnit **NOT RUN**; build Android/NDK et validation Infinix **NOT TESTED**. Cette section prévaut sur les descriptions antérieures du journal et de la récupération.


### Durcissement complémentaire du cycle de verrouillage — 29/11/2026
- Déplacé le contrôle des marqueurs `rollback.failed` depuis le constructeur vers `begin()`, après acquisition du verrou racine. Le scan de récupération ne peut donc plus observer une session active d'une autre instance avant la sérialisation.
- Ajout d'un test qui vérifie que le verrou est détenu pendant toute la session d'importation, entre `begin()` et `rollback()`, même lorsque deux instances distinctes du stockage partagent la même racine.
- Ajout d'un état de préservation en mémoire : si la restauration échoue, le nettoyage final conserve la session même si l'écriture du marqueur `rollback.failed` échoue elle-même. Cela évite que l'échec de création du marqueur entraîne la suppression des seules sauvegardes disponibles.
- Le test du cycle complet est ajouté mais **NOT RUN**. Les tests du verrou et du stockage restent tous non exécutés.
- Limites inchangées : aucun journal durable, aucune reprise automatique après crash, pas de garantie multi-fichiers crash-consistent; le verrou OS est consultatif et dépend du système de fichiers; TOCTOU résiduel; aucun adaptateur Android SAF.


### Journal durable et récupération au démarrage — implémentation source (29/11/2026)
- Ajout de `PortableDataTransactionJournalCodec` : journal PREPARED strict, UTF-8, Base64URL canonique, chemins `data/` revalidés, doublons refusés, 4 096 entrées et 1 Mio maximum.
- Le stockage écrit le journal et force son contenu avant de commencer les déplacements vers `data/`. Les fichiers existants remplacés sont déplacés dans un répertoire backup; les nouveaux fichiers sont publiés depuis le staging.
- Après publication complète, un marqueur vide `COMMITTED` est créé et forcé. Au démarrage, sous verrou racine, les sessions PREPARED sont annulées, les sessions COMMITTED sont conservées et nettoyées, et les sessions interrompues avant PREPARED sont supprimées.
- La récupération vérifie les chemins, les liens symboliques, les types de fichiers et la présence des sauvegardes; en cas d'état ambigu ou de journal invalide, elle échoue fermée et conserve la session au lieu de supprimer des données.
- Les marqueurs `rollback.failed` sont désormais réessayés via le journal au prochain démarrage; si la récupération échoue encore, l'initialisation est bloquée.
- Tests ajoutés pour codec déterministe/malformé, annulation d'un nouveau fichier interrompu, restauration d'une ancienne version, conservation d'un commit et nettoyage d'une session pré-PREPARED. **NOT RUN**.
- **Limites** : synchronisation des répertoires best-effort selon le système de fichiers; aucune garantie absolue contre perte matérielle/coupure électrique; verrou OS consultatif; accès externe non coopératif et TOCTOU résiduels; pas encore Android SAF. L'implémentation JVM n'est ni un moteur de base de données ni une preuve de durabilité sur tous les OS.
- Validation réelle : JUnit/Gradle **NOT RUN**, compilation JVM complète **NOT RUN**, Android/NDK **NOT TESTED**, Windows/Linux/Android physiques **NOT TESTED**, Infinix X6725 **NOT TESTED**.


### Idempotence du nettoyage après COMMITTED — correctif complémentaire
- Le nettoyage d'une transaction validée supprime désormais les payloads et backups, puis le journal, et supprime le marqueur COMMITTED en dernier. Une interruption pendant le nettoyage laisse donc le marqueur qui permet de reconnaître la transaction comme déjà validée.
- La récupération traite COMMITTED avant le journal : un journal déjà supprimé pendant le nettoyage n'entraîne plus une fausse interprétation PREPARED ni un rollback de données validées.
- Les marqueurs rollback.failed ne bloquent plus systématiquement toute reprise : le démarrage retente d'abord la restauration à partir du journal; si elle réussit, la session est nettoyée. Si elle échoue, l'initialisation échoue fermée et conserve les artefacts.
- Deux tests supplémentaires couvrent le nettoyage interrompu après suppression du journal et la nouvelle tentative d'un rollback précédemment marqué. **NOT RUN**.
- Durabilité de la synchronisation des répertoires reste best-effort; tests de panne réelle et validation multi-OS restent à exécuter.


### Vérification d'empreinte des anciennes versions pendant la reprise
- Le journal PREPARED enregistre désormais, pour chaque destination remplacée, la taille et le SHA-256 de l'ancienne version avant le premier déplacement.
- Pendant la récupération, le backup doit correspondre à cette empreinte avant restauration. Si le backup manque, le fichier encore présent doit lui aussi correspondre exactement à l'ancienne version; sinon l'opération échoue fermée et conserve les artefacts.
- Cette vérification empêche de supposer qu'un fichier présent est forcément l'original lorsque le backup a disparu ou a été altéré.
- Le calcul SHA-256 des anciens fichiers remplaçables ajoute un coût I/O proportionnel à leur taille; les remplacements volumineux doivent être mesurés sur appareils réels.
- Un test de backup altéré ajouté. **NOT RUN**. Le format du journal a évolué en version interne v1 de développement; aucune sauvegarde utilisateur n'utilise encore ce journal.


### Gestion de l'ambiguïté à la création du marqueur COMMITTED
- Si la création/fermeture du marqueur COMMITTED signale une erreur après que le fichier vide a effectivement été créé, le commit vérifie le marqueur. Comme toutes les publications précèdent cette étape, un marqueur valide signifie que les données sont déjà entièrement publiées : le commit est conservé et n'est pas annulé.
- Cela évite qu'une erreur de fermeture du canal déclenche un rollback alors qu'un marqueur de commit visible pourrait conduire la reprise au prochain démarrage à conserver les nouvelles données.
- Correctif source ajouté; **NOT TESTED** par exécution.


### Quotas appliquées directement par le stockage de fichiers
- Le staging JVM impose maintenant lui-même le plafond agrégé de 4 Gio et 4 096 fichiers, en plus du quota par fichier/zone, pendant la copie en flux.
- Cette défense en profondeur évite qu'un futur appelant du contrat de stockage contourne les limites globales simplement en n'utilisant pas le coordinateur d'import.
- Le compteur agrégé n'est incrémenté qu'après l'écriture complète d'un fichier; un échec ne consomme pas le budget logique de la session.
- Code ajouté; tests/compilation **NOT RUN**.


### Tests supplémentaires de reprise sûre
- Test de reprise lorsque l'ancien fichier est encore présent et correspond à l'empreinte du journal, mais que le déplacement vers backup n'a pas encore eu lieu.
- Test d'échec fermé lorsqu'un journal de transaction est malformé : le stockage refuse l'initialisation et conserve la session.
- Ces tests couvrent des états supplémentaires du protocole de reprise; ils sont **NOT RUN**.


### Journal PREPARED v2 — empreinte du payload à publier (29/11/2026)
- Le journal transactionnel enregistre désormais, pour chaque destination, la taille et le SHA-256 du nouveau contenu staged, en plus de l'empreinte de l'ancien fichier éventuellement remplacé.
- Pendant la reprise, ORION ne supprime plus aveuglément un fichier trouvé à la destination : il doit correspondre exactement au payload prévu par le journal. Sinon, récupération fail-closed et conservation des artefacts.
- Pour un remplacement, la destination publiée est vérifiée avant suppression/restauration du backup. Cela évite d'effacer un fichier inattendu apparu ou modifié après PREPARED.
- Format interne du journal incrémenté en version 2; les anciens journaux v1 sont volontairement refusés par le décodeur strict. Les sessions v1 interrompues nécessitent donc une migration manuelle/traitement par une version compatible antérieure avant mise à jour.
- Ajout de scénarios de reprise mis à jour et tests de codec adaptés. Tests **NOT RUN**; compilation JVM/Gradle, Android/NDK et appareils physiques **NOT TESTED**.


### Rollback immédiat fingerprinté — 29/11/2026
- Le même contrôle d'empreinte est appliqué au rollback dans le processus courant, pas seulement à la reprise au démarrage.
- Avant de supprimer un fichier publié, le stockage vérifie qu'il correspond encore au payload transactionnel attendu. Avant de restaurer un backup, il vérifie sa taille et son SHA-256; une destination inattendue bloque la restauration.
- En cas d'écart, le rollback est considéré incomplet, la session et ses backups sont préservés et le marqueur de récupération bloque les nouvelles écritures.
- Code ajouté; scénario de panne injectée et tests JUnit **NOT RUN**. Compilation JVM/Gradle et tests réels **NOT TESTED**.


### Instantané immuable des entrées d'import — 29/11/2026
- Le coordinateur reconstruit maintenant le manifeste canonique depuis les octets validés et utilise cet instantané pour la signature, le préflight, le staging et la vérification finale.
- La liste d'entrées d'archive et les métadonnées de chaque entrée sont copiées avant le préflight. Une callback d'ouverture de flux ne peut donc plus ajouter, retirer ou substituer des entrées via une collection mutable appartenant à l'appelant après validation.
- L'enveloppe de signature est copiée avant vérification afin d'éviter qu'un tableau mutable externe change pendant son utilisation.
- Ajout d'un test de régression qui tente de modifier simultanément le manifeste et la liste d'entrées depuis la callback d'un flux. Le test doit confirmer que seul le contenu prévalidé est publié.
- Tests **NOT RUN**; compilation Kotlin/JVM, Gradle/JUnit, Android/NDK et appareils physiques **NOT TESTED**.


### Verrou racine — prévention du ré-acquittement bloquant sur le même thread (29/11/2026)
- Le verrou de processus repose sur un Semaphore non réentrant. Un appel qui tenterait d'ouvrir une seconde session sur la même racine depuis le thread qui détient déjà un lease pouvait donc attendre indéfiniment son propre verrou.
- PortableDataRootLock.acquire() détecte maintenant ce cas avant l'attente et lève immédiatement IllegalStateException. Les acquisitions concurrentes depuis d'autres threads continuent d'attendre normalement le lease existant; la coordination interprocessus par FileChannel.lock() reste inchangée.
- Le propriétaire du lease est enregistré par racine et retiré lors de la fermeture, y compris si le lease est fermé depuis un autre thread. Les chemins d'échec d'acquisition libèrent également le sémaphore et l'enregistrement du propriétaire.
- Test de régression ajouté : ré-acquisition sur le même thread échoue rapidement, puis une nouvelle acquisition réussit après fermeture du lease initial.
- **NOT RUN** : test JUnit, compilation Kotlin/JVM et Gradle. **NOT TESTED** : processus OS distincts, Windows/Linux/Android réels et Infinix X6725.


### Vérifications complémentaires du cycle de vie du verrou — 29/11/2026
- Deux tests supplémentaires couvrent la fermeture du lease depuis un thread différent de celui qui l'a acquis (puis réacquisition par le thread initial) et l'indépendance de deux racines ORION distinctes.
- Ces tests vérifient le nettoyage de l'entrée activeOwners et l'absence de sérialisation globale inutile entre racines différentes.
- Total actuel du fichier PortableDataRootLockTest : 5 tests déclarés. Ils sont ajoutés mais **NOT RUN**; compilation Kotlin/JVM et suites Gradle **NOT RUN**.
- Le verrou reste consultatif entre processus et ne protège pas contre un processus hostile ayant accès en écriture à la racine ORION. La sûreté contre les courses de liens symboliques/TOCTOU externes n'est pas garantie par ce verrou seul.
