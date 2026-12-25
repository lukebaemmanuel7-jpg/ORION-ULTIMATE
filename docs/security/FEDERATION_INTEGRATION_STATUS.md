# ORION — État d'intégration de la confiance fédérée

Dernière mise à jour : 2026-12-09  
Branche de travail : `convergence/orion-unified-20261208`

Ce document distingue les composants présents dans le dépôt des intégrations
encore nécessaires avant toute activation réelle. « Implémenté » ne signifie
pas « testé sur appareil » ni « déployé ».

## Composants présents

| Domaine | Implémentation | Validation |
|---|---|---|
| Manifeste d'autorités v2 | Signature racine P-256, schéma strict, version et date monotones | Tests Python ajoutés, non exécutés |
| Racine Termux | Empreinte DER SHA-256 indépendante, stockage privé write-once | Tests Python ajoutés, non exécutés |
| Reprise Termux | Lecture persistante du manifeste et vérificateur racine épinglé | API runtime disponible, pas encore appelée automatiquement au démarrage |
| Ancre Android | AES-256-GCM, clé Android Keystore non exportable, version, date, digest et clé racine; distinction ancre absente/valide/invalide | Tests instrumentés ajoutés, non exécutés |
| Bundle local | Route GET protégée par Bearer, limitée à localhost, exporte uniquement la clé publique et le manifeste signé | Tests web Python ajoutés, non exécutés |
| Synchronisation Android | Challenge HMAC du runtime, lecture locale sans redirection, vérification indépendante de la signature et approbation explicite | Action accessible depuis Paramètres; compilation et tests non exécutés |
| Révocation fédérée | Registre, tombstones, anti-rejeu, ACK signé et outbox | Tests antérieurs ajoutés, exécution globale non confirmée |

## Protocole actuellement disponible

1. La clé publique racine P-256 est provisionnée côté Termux depuis un fichier
   indépendant, avec une empreinte fournie hors bande.
2. Le manifeste v2 signé est vérifié et installé dans le stockage privé Termux.
3. Le bridge localhost peut remettre à Android la clé publique DER et les octets
   exacts de l'enveloppe signée.
4. Android authentifie d'abord l'identité du runtime via challenge HMAC.
5. Android vérifie l'empreinte de la racine par rapport à la valeur indépendante,
   reconstruit le JSON canonique, vérifie le schéma v2 et contrôle lui-même la
   signature ECDSA P-256.
6. Après approbation explicite, Android conserve la racine, la version, la date
   et le digest dans un fichier AEAD chiffré par une clé Android Keystore.
7. Les versions inférieures, les mêmes versions avec un autre digest, les dates
   qui reculent et les changements silencieux de racine sont refusés.

## Travaux restants avant activation

### P0 — Consentement utilisateur et provisioning réel
- [x] Ajouter un composant Android de vérification de l'empreinte racine,
      avec saisie de l'empreinte complète obtenue hors bande et affichage de
      l'ancre actuelle.
- [x] Ajouter une confirmation explicite avant le premier épinglage et chaque
      synchronisation/avance de manifeste.
- [ ] Brancher ce composant dans un écran ou une action visible de MainActivity;
      le composant existe mais n'est pas encore invoqué par l'application.
- [ ] Provisionner une vraie clé publique racine et un manifeste signé via une
      procédure administrée; aucune clé d'autorité ne doit être générée
      automatiquement par l'application.
- [ ] Relier l'écran à
      `TermuxRuntimeCoordinator.synchronizeAuthorityManifestAnchor`.

### P0 — Démarrage CORE fail-closed
- [ ] Injecter au démarrage le registre fédéré, le vérificateur de signature
      des pairs et l'authentificateur bridge.
- [ ] Recharger le manifeste persistant avec l'empreinte indépendante.
- [ ] Comparer la version et le digest Android avec la politique Termux.
- [ ] Ne publier le handler de révocation qu'après accord de toutes les
      vérifications.
- [ ] Exposer des états explicites : non provisionné, vérifié, ancre absente,
      divergence, racine inconnue, révocation désactivée.
- [ ] Ajouter les tests de redémarrage et de refus de divergence.\n- [x] Distinguer une ancre réellement absente d'une ancre persistante corrompue; bloquer le réépinglage automatique et exposer cet état dans Paramètres.

### P1 — Rotation de racine
- [ ] Définir un format de transition signé par l'ancienne et la nouvelle racine.
- [ ] Lier la transition au digest du nouveau manifeste et à une version future.
- [ ] Ajouter une approbation utilisateur et un état de transition atomique.
- [ ] Tester les transitions interrompues et les anciennes racines révoquées.

### P1 — Résistance au rollback
- [ ] Évaluer sur l'appareil si une API anti-rollback matérielle est réellement
      disponible et accessible à l'application.
- [ ] Si aucune API adéquate n'existe, documenter et adopter un témoin externe
      indépendant ou accepter explicitement la limite de restauration complète.
- [ ] Ne pas qualifier le fichier AtomicFile chiffré de compteur matériel.

### P1 — Validation complète
- [ ] Exécuter les tests Python ciblés sur Termux.
- [ ] Exécuter les tests instrumentés Android sur émulateur compatible puis sur
      appareil.
- [ ] Ajouter un test E2E Android ↔ Termux du bundle, de l'approbation et du
      refus de rollback.
- [ ] Tester absence de clé, manifeste corrompu, racine changée, réponse HTTP
      redirigée, bridge non authentifié, restauration d'ancienne sauvegarde.
- [ ] Vérifier que le bridge reste lié à localhost et n'est jamais exposé sur
      Internet.
- [ ] Produire des preuves de tests et les consigner ici.

## Limites de sécurité connues

- Android Keystore rend la clé AES non exportable, mais ne fournit pas à lui
  seul un compteur monotone matériel.
- Un ancien fichier AEAD valide restauré avec la même clé Keystore peut
  restaurer une ancienne version de l'ancre. La protection contre ce scénario
  exige une ancre externe ou un service matériel anti-rollback vérifié.
- La clé privée racine n'est jamais requise dans Termux ni dans Android.
- Le bundle contient seulement la clé publique et le manifeste signé; il est
  protégé par le jeton bridge et l'écoute localhost.
- Le chargement persistant du manifeste n'est pas encore activé automatiquement
  par le launcher.
- Les tests listés ne sont pas considérés exécutés tant qu'une sortie de test
  réelle n'a pas été enregistrée.

## Fichiers principaux

- `termux-runtime/orion_federation_root_verifier.py`
- `termux-runtime/orion_federation_authority_policy.py`
- `termux-runtime/orion_termux_runtime.py`
- `termux-runtime/orion_termux_web.py`
- `termux-runtime/start_orion_termux.py`
- `android-app/app/src/main/java/com/orion/assistant/core/AndroidKeystoreAuthorityManifestAnchor.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/AndroidOrionFederationIdentityService.kt`
- `android-app/app/src/main/java/com/orion/assistant/TermuxRuntimeCoordinator.kt`
- `android-app/app/src/main/java/com/orion/assistant/OrionFederationAuthorityConsentUi.kt`
- `android-app/app/src/androidTest/java/com/orion/assistant/AndroidKeystoreAuthorityManifestAnchorTest.kt`
- `termux-runtime/tests/test_orion_federation_root_verifier.py`
- `termux-runtime/tests/test_orion_termux_web.py`


## Vague du 9 décembre 2026 — composant de consentement Android

Le composant `OrionFederationAuthorityConsentUi` a été ajouté. Il :
- exige une empreinte SHA-256 de 64 caractères fournie par l'utilisateur depuis
  un canal indépendant de Termux;
- affiche l'ancre actuellement épinglée (racine, version et digest) lorsqu'elle
  existe;
- présente une seconde boîte de confirmation nommant précisément l'empreinte
  à approuver;
- appelle `synchronizeAuthorityManifestAnchor` uniquement après approbation;
- exécute le réseau et la vérification cryptographique sur un exécuteur
  d'arrière-plan et renvoie le résultat sur le thread UI;
- ne crée aucune clé racine et n'active pas la révocation à lui seul.

**Intégration UI :** le composant est désormais instancié depuis les
Paramètres Android, dans la section Android–Termux. L'ancre est conservée dans
le stockage persistant protégé par Keystore et réutilisée à la recréation de
l'activité. L'action exige un jeton bridge déjà appairé, puis affiche le
résultat de la vérification. Le message de succès précise que cela n'active
pas à lui seul la révocation fédérée. Les tests de compilation et
d'instrumentation ne sont pas exécutés.


## Vague d'intégration — 9 décembre 2026

### Action Android réellement raccordée
- `MainActivity` conserve une instance de
  `AndroidKeystoreAuthorityManifestAnchor`, qui réutilise le même fichier
  persistant et la même clé Keystore entre les activités.
- Une carte « Confiance fédérée — racine d’autorité » est ajoutée aux
  Paramètres, sous la liaison Android–Termux. Elle affiche l'empreinte, la
  version et le digest de l'ancre lorsqu'ils sont disponibles.
- L'action refuse de commencer si aucun jeton bridge n'est enregistré.
- Elle ouvre le composant de consentement, qui demande l'empreinte indépendante,
  recueille une confirmation distincte, puis appelle le coordinator sur
  l'exécuteur d'arrière-plan.
- Après succès, l'interface affiche la version vérifiée et rappelle que la
  révocation n'est pas automatiquement activée.

### Fichiers modifiés
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`
- `android-app/app/src/main/java/com/orion/assistant/OrionFederationAuthorityConsentUi.kt`
- `docs/security/FEDERATION_INTEGRATION_STATUS.md`

### Limites non levées
- Le provisionnement de la racine reste une opération administrative hors bande;
  aucune empreinte ni clé réelle ne peut être inventée par le dépôt.
- Le launcher Termux ne charge pas encore automatiquement la politique
  persistante : l'activation exige un vérificateur racine de confiance, un
  registre et des callbacks d'autorité correctement provisionnés.
- La synchronisation d'ancre ne constitue pas une preuve que les registres
  Android et Termux sont identiques; la comparaison bidirectionnelle reste à
  implémenter.
- Aucune rotation de racine n'est activée.
- Aucun test ni build n'a été exécuté dans cette phase. Un test instrumenté couvre désormais les états ancre absente, valide et corrompue, mais il reste à être exécuté. Les tests restent à
  lancer dans un environnement Android/Termux approprié, puis à valider sur
  émulateur avant tout essai sur appareil.


### Durcissement de l'état de l'ancre
Le stockage Android expose désormais `NOT_PROVISIONED`, `VALID` et
`INVALID`. Une ancre existante illisible ou incohérente bloque l'écran de
consentement : l'application ne présente plus cet état comme une première
installation et n'essaie pas de remplacer le fichier. La carte Paramètres
affiche également l'état bloqué. Un test instrumenté couvre l'absence, la
présence valide puis la corruption du fichier et le refus de réépinglage.


## Vague suivante — diagnostic de démarrage fédéré (9 décembre 2026)

Le runtime expose désormais `federation_startup` dans `/api/status` et dans
la commande locale `/status`. Le diagnostic est en lecture seule et distingue :

- `NOT_PROVISIONED` : aucun manifeste lisible n'est installé ;
- `MANIFEST_PRESENT_HANDLER_DISABLED` : des octets de manifeste sont présents,
  mais le runtime ne prétend pas que leur signature a été vérifiée ;
- `STORAGE_BLOCKED` / `STORAGE_INVALID` : stockage non privé, lien
  symbolique, fichier non régulier ou incohérence détectée ;
- `ROOT_KEY_NOT_PINNED` : manifeste présent, mais fichier de clé racine
  absent ; aucune vérification d'autorité n'est possible ;
- `MANIFEST_PRESENT_HANDLER_DISABLED` : manifeste et fichier de racine
  présents, mais leur vérification n'est pas attestée par le runtime ;
- `HANDLER_CONFIGURED_UNVERIFIED` : un handler a été injecté, mais aucune
  version de manifeste persistante vérifiée n'est associée à cette activation ;
- `ACTIVE_POLICY_VERIFIED` : handler installé et version positive d'un
  manifeste validé par la procédure persistante.

Le champ `activation_requires` énumère les dépendances nécessaires lorsque
l'activation n'est pas confirmée. Aucun secret, clé privée, jeton bridge,
contenu de manifeste ou fingerprint n'est exposé par ce diagnostic.

Fichiers ajoutés/modifiés :
- `termux-runtime/orion_federation_startup.py`
- `termux-runtime/tests/test_orion_federation_startup.py`
- `termux-runtime/orion_termux_runtime.py`

Quatre tests unitaires couvrent l'absence de manifeste, la présence non
vérifiée, l'activation confirmée et le cas d'un handler sans version vérifiée.
Ils sont ajoutés mais **non exécutés** dans cette session.

Cette amélioration ne provisionne aucune autorité et ne configure pas le
handler au démarrage. Le launcher reste volontairement fermé tant que les
dépendances de confiance ne sont pas fournies explicitement. Le diagnostic
n'est pas une preuve de comparaison des registres Android et Termux, ni un
contrôle anti-rollback matériel. Le bridge web reste lié à localhost.


### Durcissement du diagnostic — lecture strictement passive

Le module `orion_federation_startup.py` ne fait plus appel au magasin de
manifestes pour lire l'état : cette API prépare les répertoires et n'était donc
pas strictement en lecture seule. Le diagnostic utilise désormais `lstat()`
sur les composants attendus, refuse les liens symboliques, vérifie le type,
le propriétaire et les permissions, et ne crée aucun répertoire ni fichier.
Il ne lit ni n'exporte les octets du manifeste ou de la clé.

Les tests ajoutés couvrent maintenant six scénarios : stockage absent sans
création de répertoires, manifeste non vérifié, racine absente, activation
confirmée, handler sans version vérifiée et répertoire fédéré symbolique.
Deux tests supplémentaires du runtime vérifient l'exposition de l'état et
l'absence d'activation après échec de chargement du manifeste.

Ces tests restent **non exécutés**. La présence d'un fichier de clé racine
n'établit pas à elle seule que son empreinte a été comparée à une valeur
indépendante ; seul le chemin de configuration persistante qui vérifie cette
empreinte peut autoriser l'activation. Le diagnostic est indicatif, pas un
audit cryptographique.

### Correctif de sûreté du diagnostic — 9 décembre 2026

Le diagnostic refuse désormais de rapporter `ACTIVE_POLICY_VERIFIED` si le
manifeste ou la clé publique racine ont disparu, si un répertoire est invalide,
ou si les permissions/propriétaires ne sont plus acceptables. Un handler déjà
configuré et une ancienne version en mémoire ne peuvent donc plus masquer un
stockage manquant ou invalide. Les tests couvrent explicitement ces cas.

La vérification reste volontairement passive : elle confirme la présence et
les permissions des fichiers, mais ne relit pas leur contenu pour recalculer
la signature à chaque appel de `/api/status`. Elle n'est donc pas un audit
cryptographique continu et ne détecte pas une modification du contenu qui
préserve taille et permissions. Le chemin d'initialisation doit désactiver le
handler dès qu'un rechargement ou une vérification échoue. Aucun statut
diagnostique ne remplace cette vérification d'autorité.


## Vague suivante — diagnostic CLI passif (9 décembre 2026)

La commande locale suivante est disponible :

    python start_orion_termux.py --federation-authority-status --data "$HOME/ORION_DATA"

Elle inspecte uniquement les métadonnées de stockage fédéré et affiche un
snapshot explicitement marqué `DISK_ONLY_PASSIVE`. Elle force
`handler_configured=false` et `verified_manifest_version=null`, indique que
la signature cryptographique n'a pas été revérifiée et ne démarre ni runtime,
ni serveur, ni handler. Cette commande est un outil de diagnostic, pas une
commande d'activation ou une preuve de validité cryptographique.

Un test de contrat du launcher vérifie la présence de ces garde-fous. Il est
ajouté mais non exécuté. La vérification cryptographique réelle reste la
commande distincte `--verify-federation-authority`, qui exige l'empreinte
indépendante de la racine.

### État corrigé du chantier de consentement Android

Les sections historiques de ce document décrivent plusieurs étapes successives.
L'état le plus récent prévaut : l'action de consentement est déjà raccordée
dans les Paramètres de `MainActivity` et appelle
`TermuxRuntimeCoordinator.synchronizeAuthorityManifestAnchor`. Le
provisionnement réel de la racine et du manifeste demeure une opération
administrative hors bande. Cette synchronisation n'active pas le handler de
révocation et ne prouve pas l'égalité des registres Android et Termux.


## Liaison du diagnostic à l'empreinte du manifeste vérifié

Le runtime conserve désormais en mémoire le SHA-256 exact des octets du
manifeste qu'il a chargé et validé au moment de la configuration. Le diagnostic
relit le fichier avec un descripteur non-suiveur de lien symbolique, contrôle
son type, propriétaire, permissions et taille, puis compare son empreinte
à celle qui a été vérifiée. Un remplacement ou une modification du manifeste
après configuration apparaît comme `MANIFEST_CHANGED_SINCE_VERIFICATION` ;
le diagnostic ne rapporte alors plus `ACTIVE_POLICY_VERIFIED`.

Cette comparaison d'empreinte n'est pas une nouvelle validation de signature
et ne vérifie pas l'état interne du registre, des adaptateurs ni de la clé
racine. Le handler configuré continue d'utiliser la politique validée en
mémoire ; l'état signale une divergence entre la copie persistée et celle
chargée. Toute réinitialisation doit recharger et revérifier le manifeste
avant de publier un nouveau handler.

Deux tests supplémentaires couvrent le manifeste inchangé et le remplacement
de contenu de même longueur. Ils sont ajoutés mais non exécutés.

## Correctif de sûreté — publication différée du handler Termux

Le chemin de configuration depuis le manifeste persistant a été renforcé : le handler est maintenant construit avec `publish=False`. Le manifeste est relu après validation cryptographique, puis relu une seconde fois après l'initialisation de l'identité. Le handler et son état de version/digest ne sont publiés qu'après concordance des deux lectures. Toute exception réinitialise l'état d'activation. Cela ferme la fenêtre où une erreur de lecture finale pouvait laisser une route de révocation active après un échec de configuration.

Un test injecte les échecs de lecture avant et après la construction du candidat et vérifie que le handler reste absent, y compris pendant la seconde lecture. **Test ajouté, non exécuté.** Cette protection ne fournit pas de compteur matériel anti-rollback et ne supprime pas la nécessité de tests Android–Termux de bout en bout.


---

## État consolidé après audit de la branche cible — 25 décembre 2026

Cette section prévaut sur les listes historiques plus anciennes lorsqu'elles se contredisent. Audit effectué sur `orion-ultimate-remix1`, sans exécution de tests ni activation de service.

### Contrôles de code confirmés
- **Identité et appairage :** clés privées Android conservées dans Android Keystore; identité Termux isolée dans son magasin de clés; appairage fondé sur des preuves de possession et une approbation explicite.
- **Autorités Termux :** `OrionFederationAuthorityPolicy` exige une autorité épinglée, une capacité strictement limitée à `federation:revoke`, une fenêtre de validité et la concordance de l'identifiant et de l'empreinte SHA-256 de la clé publique.
- **Manifeste :** enveloppe signée par une racine P-256 fournie hors bande; champs et clés JSON stricts; limite de taille; stockage privé, verrouillage, écriture atomique et versions monotones.
- **Démarrage :** `configure_federation_revocation_handler_from_persistent_manifest` désactive d'abord le handler, vérifie le manifeste persistant, initialise l'identité, relit les octets du manifeste et ne publie le handler qu'après concordance. Une exception laisse le handler désactivé.
- **Android :** outbox dédiée chiffrée par Android Keystore, écriture atomique, événements immuables, transitions d'état vérifiées et récupération des leases; le vérificateur ACK consulte le pair épinglé et un magasin anti-rejeu persistant.
- **Transport Android :** HTTPS uniquement, jeton bridge fourni par un fournisseur injecté, vérification du nom d'hôte, redirections désactivées, délais et tailles de messages bornés.
- **Diagnostic :** le statut de démarrage est explicitement passif et ne se présente pas comme une nouvelle vérification cryptographique.

### Limites et conditions avant activation réelle
1. Le provisioning de la clé racine et du manifeste reste une opération administrative hors bande; aucune clé ni empreinte ne doit être inventée par le runtime.
2. La configuration du handler Termux est une opération explicite. Le simple démarrage du runtime ne suffit pas à prouver que le registre, l'autorité, l'authentificateur bridge et les callbacks de signature ont été fournis et validés.
3. Le launcher expose le diagnostic et les commandes de provisioning/vérification; il ne doit pas être décrit comme activant automatiquement la révocation.
4. Les tests Python, instrumentés Android et E2E Android↔Termux doivent être exécutés sur les environnements prévus avant toute qualification STABLE ou activation de production.
5. Le stockage logiciel Termux ne protège pas contre la restauration complète d'une ancienne copie de tout le répertoire de données. La limite anti-rollback matérielle ou externe demeure à traiter séparément.

### Correction de périmètre d'audit
Un prototype TypeScript de fédération trouvé dans le commit `1baa96d317f1f8ffbb1b08a281405ad18999cb63` appartient à une ligne divergente et n'est pas le code de fédération présent sur la branche cible auditée ici. Ses défauts ne sont donc pas attribués à l'implémentation Android/Termux de cette branche.

**Statut global :** implémentation substantielle présente, démarrage conditionnel et fail-closed; provisioning et validation sur appareils encore requis. Aucun test, build, déploiement ou activation n'est attesté par cet audit.


### Correctif de frontière de persistance de la racine — 25 décembre 2026

L'audit a relevé que `persist_root_key_once` dépendait auparavant de l'appelant pour avoir déjà validé le type de clé et la correspondance empreinte/clé. Un appel direct avec une empreinte erronée pouvait donc occuper le slot write-once avec une valeur qui échouerait ensuite à la vérification normale. La fonction vérifie maintenant elle-même, avant toute création de fichier, que :
- le PEM est une clé publique SubjectPublicKeyInfo canonique;
- la courbe est P-256;
- l'empreinte SHA-256 du DER correspond exactement à l'empreinte indépendante fournie.

Deux tests couvrent l'empreinte incorrecte et la clé non-P-256, avec vérification que le slot write-once reste libre après refus. **Tests ajoutés, non exécutés.**


### Raccordement Android du transport de révocation — point à fermer

Le transport `AndroidOrionFederationRevocationHttpsTransport` et la fabrique
`federationRevocationDeliveryCoordinator(...)` sont présents. Dans les fichiers
de composition et d'interface inspectés (`OrionApplication`, `MainActivity`,
`AndroidOrionAgentRuntime` et `TermuxRuntimeCoordinator`), aucun appel
effectif à cette fabrique ou au transport n'a été identifié. Aucun test dédié
du transport HTTPS n'a non plus été repéré dans les tests Android instrumentés
consultés.

En conséquence, ne pas déclarer la livraison de révocation Android raccordée
à l'interface ou au CORE. Le raccordement devra rester une action explicitement
approuvée, utiliser un endpoint Termux local de confiance et être couvert par
des tests de refus HTTP, redirection, certificat, hôte non autorisé, délai et
réponse trop volumineuse. Aucune activation réseau n'est effectuée par ce
constat.


### Épinglage de l'hôte du transport Android — 25 décembre 2026

Le transport de révocation Android exige maintenant un nom d'hôte Termux
explicitement fourni depuis la configuration de confiance. L'URL doit être en
HTTPS, viser exactement cet hôte, ne contenir ni identifiants, ni requête, ni
fragment, et utiliser le chemin de révocation attendu. La destination est
validée **avant** l'appel au fournisseur du jeton bridge. Des tests unitaires
couvrent l'hôte approuvé, un hôte distant, les variantes d'URL interdites et
le fait que le jeton n'est pas demandé pour une destination non approuvée.
**Tests ajoutés, non exécutés.**

Cette protection prépare une future intégration sûre; elle ne raccorde pas
encore le transport au CORE ou à une action de révocation dans l'interface.


### Première frontière de livraison Android raccordée au conteneur applicatif — 25 décembre 2026

Le conteneur applicatif expose désormais un service d'identité fédérée passif
(il ne crée aucune clé ni appairage à l'initialisation) et une fabrique explicite
du coordinateur de livraison. Cette fabrique exige que l'appelant fournisse
l'hôte Termux exact, la fabrique TLS de confiance et le fournisseur de jeton;
aucun endpoint, certificat ou secret par défaut n'est inventé.

Le nouvel adaptateur Android :
- refuse avant toute opération si l'approbation humaine explicite manque;
- relit l'identité locale existante sans en créer une;
- exige que le répondant soit toujours épinglé, non expiré et identique sur
  l'identifiant, la clé de signature, la clé d'accord et la version de protocole;
- exige un événement déjà enregistré dans l'outbox chiffrée pour ce répondant;
- délègue ensuite au coordinateur CORE existant, qui gère lease, envoi des
  octets immuables, validation cryptographique de l'ACK et reprise bornée.

**Limite importante :** cette passe raccorde le service et la fabrique au
conteneur applicatif, mais n'ajoute pas encore de bouton ou de worker qui
déclenche la révocation. Aucun agent/modèle n'obtient l'accès à cette méthode.
Le déclenchement UI doit être construit avec un écran de confirmation dédié,
après provisionnement d'un endpoint TLS Termux vérifié hors bande. Tests et
compilation non exécutés.

## Approbation humaine à usage unique — durcissement du cycle de vie — 25 décembre 2026

La frontière d'approbation Android affiche l'événement, le répondant, l'empreinte de sa clé et la destination HTTPS exacte. Elle refuse la confirmation si l'identité locale, le pair épinglé, l'événement en outbox ou l'endpoint exact ne sont pas valides. La livraison exige un identifiant d'approbation aléatoire à usage unique, lié par empreinte SHA-256 à l'événement, au matériel de clé du répondant et à l'endpoint, avec une durée de validité de deux minutes.

**Durcissement réalisé dans cette passe :**
- les approbations ne sont plus stockées dans SharedPreferences;
- le jeton et son empreinte restent uniquement en mémoire du processus Android;
- l'expiration utilise l'horloge monotone `SystemClock.elapsedRealtime()`, et non l'horloge civile modifiable;
- chaque tentative consomme le jeton avant la vérification de son empreinte ou de son expiration;
- le nombre d'approbations en attente est plafonné à 16 et les entrées expirées sont purgées lors d'une nouvelle émission;
- un arrêt ou redémarrage du processus invalide toutes les approbations en attente, ce qui est volontairement fail-closed;
- la livraison refuse l'exécution sur le thread UI, car le transport HTTPS est bloquant; l'approbation n'est pas consommée par ce refus;
- la fabrique applicative et le coordinateur ont été ajustés pour supprimer toute dépendance au stockage persistant d'approbation.

**Non terminé :** aucun écran Paramètres ne déclenche encore `confirmAndIssue`; aucun endpoint Termux de révocation HTTPS ni sa configuration TLS de confiance n'est provisionné dans l'application. Aucun agent ou modèle n'a accès à cette capacité. Aucun test, build Gradle, test instrumenté, test Termux ou test E2E n'a été exécuté dans cette passe. L'envoi réel demeure désactivé tant que le provisioning et l'interface humaine ne sont pas raccordés.


### Vérification du démarrage Termux et du transport HTTP — 25 décembre 2026

L'inspection croisée de `start_orion_termux.py`, `orion_termux_runtime.py` et `orion_termux_web.py` confirme les limites suivantes :

- le runtime initialise `federation_revocation_handler` à `None`;
- il expose des méthodes CORE explicites de configuration, dont le chargement du manifeste persistant signé, mais le chemin normal de démarrage n'appelle aucune de ces méthodes;
- le diagnostic de statut inspecte les fichiers et l'état mémoire; il ne revalide pas lui-même la signature et ne configure pas le handler;
- le serveur web Termux actuel est un `ThreadingHTTPServer` lié à localhost et renvoie une URL `http://127.0.0.1`; ce serveur n'est pas le transport HTTPS attendu par Android;
- la route `/api/federation/revocations` est protégée par le jeton bridge et répond explicitement 503 tant que le handler n'a pas été configuré.

**Conclusion :** même après installation et vérification du manifeste, la révocation n'est pas activée automatiquement. Le serveur web local existant ne doit pas être présenté comme un endpoint TLS compatible avec le transport Android. Il manque un adaptateur HTTPS dédié, un certificat et une confiance client provisionnés hors bande, ainsi qu'un mécanisme de démarrage explicite qui réinjecte les dépendances vérifiées sans élargir l'autorité du bridge. Aucune activation ni écoute réseau supplémentaire n'a été effectuée.


### Adaptateur HTTPS dédié de révocation — 25 décembre 2026

Le raccordement de transport a maintenant une implémentation source dans termux-runtime/orion_federation_revocation_transport.py :

- serveur HTTPS dédié, distinct de la console HTTP et du transport mTLS de synchronisation;
- écoute limitée à une adresse loopback (127.0.0.1 ou localhost), sans option LAN;
- TLS 1.2 minimum; le contexte serveur et le certificat/clé restent fournis par l'hôte, sans génération ni remplacement automatique;
- authentification du jeton bridge avant l'appel au handler;
- route POST unique /api/federation/revocations, type MIME strict, longueur explicite et bornée, refus de Transfer-Encoding, des redirections implicites et des chemins avec query;
- quatre emplacements de traitement simultanés au maximum, délais socket bornés, réponses et journaux sans corps ni secret;
- arrêt explicite et démarrage explicite; aucune écoute automatique.

Le handler de révocation sépare maintenant son entrée authentifiée interne de son entrée autonome. Le runtime CORE expose une fabrique qui refuse de créer le serveur si la politique de révocation n'est pas déjà activée et exige un véritable OrionBridgeAuthenticator. Cette fabrique crée le serveur mais ne le démarre pas; son propriétaire doit appeler start().

**Limites toujours ouvertes :** le démarrage normal Termux ne provisionne ni ne réactive encore automatiquement la politique d'autorité; aucun certificat serveur ni ancre de confiance correspondante n'est installé pour Android; le jeton bridge n'est pas encore provisionné dans le stockage Android; aucun écran utilisateur n'orchestre la création, le démarrage et l'arrêt du serveur. Le canal reste donc non déployable et aucun envoi réel n'est autorisé.

Huit tests unitaires d'intégration TLS locale sont maintenant présents pour le transport (certificat temporaire de test, jeton valide/invalide, rejet des en-têtes Authorization dupliqués, route, type MIME, limite loopback et cycle de vie). **Ces tests ont été écrits mais pas exécutés**; aucun test Gradle, Termux, E2E ou build n'a été exécuté dans cette passe.


**Complément d'intégration CORE :** le runtime expose maintenant trois opérations séparées : création, démarrage explicite et arrêt du listener. La reconfiguration de la politique arrête d'abord tout listener existant; la fermeture du runtime arrête également le serveur. Une opération dédiée configure le handler à partir du manifeste persistant vérifié et lie le même objet OrionBridgeAuthenticator à la fabrique HTTPS. Les appels directs au handler restent refusés par défaut; seul le transport, après validation du bearer, utilise l'entrée interne authentifiée. Cela ne constitue pas une activation automatique au démarrage ni un écran de provisionnement.


### Ancrage TLS et secret bridge côté Android — 25 décembre 2026

Android dispose maintenant de AndroidTermuxBridgeTlsTrust :

- le jeton bridge et l'empreinte SHA-256 du certificat TLS serveur sont stockés ensemble dans le fichier de préférences chiffré AES-256-GCM par Android Keystore;
- les deux valeurs sont écrites/supprimées dans une seule mise à jour atomique du fichier chiffré;
- le gestionnaire de confiance n'accepte que le certificat feuille dont l'empreinte correspond exactement à celle provisionnée, vérifie sa période de validité et laisse la vérification de nom d'hôte HTTPS active;
- aucune confiance TOFU, aucun certificat découvert sur le réseau, aucun jeton ou pin par défaut;
- la fabrique OrionApplication ne construit le coordinateur de révocation qu'après provisionnement explicite des deux valeurs.

Des tests JVM couvrent le refus d'un jeton invalide, d'une empreinte invalide et l'absence de configuration. Ils ont été ajoutés mais pas exécutés.

**Manque restant :** aucun écran ou protocole d'appairage ne collecte encore le jeton et l'empreinte depuis un canal indépendant et authentifié. La méthode de provisionnement est une API interne de préparation, pas une procédure d'appairage utilisable. Le certificat Termux et son contexte TLS restent à provisionner; aucun test Android instrumenté ni échange réel n'a été effectué.


## Provisionnement explicite du certificat TLS localhost — 25 décembre 2026

Le module `termux-runtime/orion_federation_tls_provisioning.py` ajoute une primitive de provisionnement locale, sans activation automatique :

- clé EC P-256 et certificat auto-signé limité aux SAN `localhost`, `127.0.0.1` et `::1`;
- certificat serveur avec usage étendu `serverAuth`, validité de 90 jours et TLS 1.2 minimum au chargement;
- clé privée créée en mode 0600 dans `data/security/federation`, certificat public en mode 0644;
- publication atomique sans écrasement; une identité existante provoque un refus, aucune rotation implicite;
- refus des composants de chemin symboliques; chargement refusé si la clé privée est trop accessible;
- retour de l'empreinte SHA-256 publique pour une future procédure d'appairage authentifiée.

Cinq tests couvrent les SAN, les usages du certificat, les permissions, le chargement du contexte TLS, le refus d'écrasement et les liens symboliques. **Ils sont écrits mais non exécutés.**

**Limites inchangées :** ce module n'est pas encore appelé par le launcher ou le runtime; il ne démarre pas le serveur, n'active pas le handler, ne transmet pas la clé privée, ne configure pas Android et ne fournit pas de canal hors bande pour authentifier l'empreinte. Il s'agit d'une primitive de provisioning, pas d'un parcours d'appairage opérationnel.


### Durcissement du stockage TLS et raccordement à la fabrique CORE — 25 décembre 2026

Le provisionneur local a été durci avant son raccordement :
- il refuse les racines et répertoires TLS qui ne sont pas des répertoires réels appartenant à l'utilisateur courant;
- la chaîne de répertoires existante doit rester privée (mode 0700); le provisionneur ne corrige plus silencieusement les permissions d'un dossier préexistant;
- le chargement refuse les liens symboliques, les fichiers non réguliers, les fichiers appartenant à un autre utilisateur, les clés dont le mode n'est pas exactement 0600 et les certificats modifiables par groupe/autrui;
- l'écriture atomique nettoie les deux fichiers publiés si la publication ou la synchronisation du répertoire échoue;
- la date d'expiration est formatée de façon compatible avec les versions de cryptography qui exposent la date X.509 historique.

Le runtime CORE expose maintenant la route explicite
`federation.revocation.https.server.create_provisioned`. Elle :
1. exige un handler actif, une version de manifeste persistante vérifiée et son empreinte SHA-256, ainsi que le même `OrionBridgeAuthenticator` déjà lié à l'activation CORE;
2. vérifie ces prérequis et relit l'état/digest du manifeste persistant avant même de charger le certificat;
3. charge le contexte TLS provisionné sous `data/security/federation`;
4. crée le serveur HTTPS loopback sans le démarrer.

La fabrique existante utilisant un contexte TLS fourni par l'hôte applique désormais les mêmes prérequis de politique persistante vérifiée. Le démarrage reste une opération CORE distincte et explicite. Aucun certificat n'est créé automatiquement, aucun secret n'est transmis à Android et aucune confiance distante n'est établie par cette route.

Quatre tests supplémentaires couvrent les permissions de la racine et des répertoires intermédiaires, le dossier TLS trop ouvert et le certificat symbolique. Trois tests runtime couvrent le refus avant chargement du contexte TLS, le rejet d'un manifeste modifié après vérification et la création sans démarrage du listener. **Les neuf tests de provisionnement et les tests runtime restent écrits mais non exécutés.** Aucun build, test Termux, test Android ou E2E n'a été exécuté dans cette passe.

**Limites restantes :** le manifeste d'autorité et sa racine doivent toujours être provisionnés et vérifiés séparément; l'activation persistante au démarrage n'est pas automatique; la confiance TLS et le jeton bridge doivent être transmis à Android par un canal indépendant et authentifié; aucun écran humain ne déclenche encore le parcours complet. Aucun envoi de révocation réel n'est autorisé.


### Appairage manuel Android–Termux du canal TLS — 25 décembre 2026

Le parcours d'appairage est maintenant relié aux composants existants, sans découverte automatique de confiance :

- `start_orion_termux.py --provision-federation-tls --data CHEMIN` crée explicitement le certificat P-256 loopback s'il n'existe pas; le refus d'écrasement reste actif et aucun listener n'est démarré.
- `--show-federation-tls-pairing` affiche, uniquement sur demande explicite depuis un terminal interactif local (refus de sortie redirigée), le jeton bridge privé et l'empreinte SHA-256 du certificat public. La fonction de résumé relit et valide la paire certificat/clé, les SAN loopback, la clé P-256, l'EKU serveur et la période de validité. Elle ne renvoie jamais la clé privée.
- Dans Paramètres Android > Liaison Android–Termux, l'utilisateur saisit manuellement le jeton et l'empreinte. L'écran valide le format, affiche une confirmation de l'empreinte et utilise `AndroidTermuxBridgeTlsTrust` pour enregistrer ensemble le jeton et le pin dans les préférences chiffrées par Android Keystore.
- Le pin existant est relu dans le formulaire pour éviter de le supprimer lors d'une modification du jeton. La dissociation Android efface désormais le jeton et le pin ensemble.
- Le pin est une confiance explicite par empreinte du certificat feuille; le contrôle de nom d'hôte HTTPS reste actif. Aucune empreinte n'est acceptée depuis une réponse réseau, aucun trust-on-first-use n'est introduit.

Si l'utilisateur ne renseigne pas de pin, le bridge HTTP existant peut rester appairé, mais la fabrique de livraison fédérée HTTPS reste indisponible. La rotation du certificat n'est pas automatique : il faut une procédure séparée, avec nouvel échange manuel du pin. Le jeton bridge reste un secret sensible; la commande d'affichage ne doit être exécutée que localement et sa sortie ne doit pas être partagée.

**Tests ajoutés mais non exécutés :** dix tests Python de provisionnement/résumé TLS, trois tests runtime de fabrique CORE et sept tests JVM de stockage/pinning Android. Aucun test, build, démarrage de listener, synchronisation Termux, validation Android ou E2E n'a été exécuté dans cette passe.

**Limites restantes :** appairage manuel seulement; pas de QR ni de canal d'approbation distant; le serveur TLS n'est toujours pas démarré; l'activation persistante de la politique fédérée au démarrage Termux reste à raccorder; aucune livraison de révocation réelle n'est autorisée.

### Parcours opérateur CORE et couverture du cycle de vie — 25 décembre 2026

Le parcours d'activation reste une séquence d'opérations CORE explicites, sans démarrage implicite :
1. `federation.revocation.configure_persistent_bridge` reçoit le registre de pairs, le vérificateur de signature, l'authentificateur bridge existant, l'empreinte de racine provisionnée hors bande et, si nécessaire, le manifeste signé.
2. `federation.revocation.https.server.create_provisioned` vérifie de nouveau la politique persistante et charge l'identité TLS provisionnée, sans bind ni démarrage.
3. `federation.revocation.https.server.start` revalide désormais la politique persistante, son empreinte et l'authentificateur au moment exact du bind, puis impose l'adresse IPv4 loopback canonique `127.0.0.1`.
4. `federation.revocation.https.server.endpoint` ne publie l'URL qu'après le bind réussi; elle renvoie le port effectivement lié.
5. `federation.revocation.https.server.stop` libère le listener. La fermeture du runtime fait de même.

Le démarrage échoue si la politique a changé entre création et bind, si le handler ou l'authentificateur n'est plus actif, ou si le port est occupé. Aucun fallback vers un autre port n'est effectué. L'endpoint reste une valeur locale à transférer manuellement; aucun envoi automatique vers Android n'est ajouté. Le CORE fournit donc les étapes opérateur, mais pas encore un écran Android qui orchestre la livraison ni un transfert automatique de l'endpoint.

**Tests ajoutés (non exécutés)** : trois tests transport couvrent publication après bind, conflit de port sans fuite de listener et démarrage strictement explicite; deux tests runtime couvrent la séquence démarrage/publication/arrêt, le refus de démarrer sans handler, l'arrêt à la fermeture du runtime, le rejet d'une adresse non canonique et le refus si la politique persistante change après création. Les tests précédents de transport et de provisionnement restent présents. Aucun GitHub Actions, test local, test Termux, build Gradle ou E2E n'a été lancé dans cette passe.


### Cycle de vie explicite et publication de l'endpoint HTTPS (25 décembre 2026)

Le CORE Termux expose trois opérations distinctes : création du serveur à partir de l'identité TLS provisionnée, démarrage explicite, puis arrêt explicite. La création ne bind aucun socket. Le démarrage renvoie l'adresse réellement liée par le système; l'arrêt, la reconfiguration de la politique et la fermeture du runtime ferment le listener existant. Le démarrage normal ne crée ni ne démarre ce serveur.

Une route CORE séparée, federation.revocation.https.server.endpoint, ne publie l'URL qu'après le bind réussi. Elle renvoie l'URL HTTPS exacte construite à partir de l'adresse IPv4 loopback effectivement liée et du port réellement attribué, avec le chemin de révocation fixe. Elle refuse de publier un endpoint si le listener n'est pas actif ou si l'adresse liée n'est pas une IPv4 loopback. L'URL ne contient aucun jeton ni secret. Le transport conserve le contrôle de l'hôte et du chemin côté Android.

Cette publication est une donnée de configuration locale destinée à un transfert humain contrôlé; elle n'effectue aucun appairage automatique et ne pousse rien vers Android. Aucun démarrage CLI ou automatique n'est ajouté : l'activation de la politique d'autorité, du handler et de l'authentificateur reste une opération explicitement provisionnée par l'hôte. Aucun envoi de révocation réel ni essai E2E n'est autorisé ou revendiqué. Les tests du point 4 de la demande de développement n'ont pas été ajoutés dans cette passe.
