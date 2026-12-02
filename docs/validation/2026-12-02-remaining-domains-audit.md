# ORION — audit actualisé des sept domaines prioritaires

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Modifications intégrées dans ce cycle

### Synchronisation et cryptographie
- Identités P-256 côté Termux : signature ECDSA/SHA-256, accord ECDH, dérivation HKDF-SHA-256 et chiffrement AES-256-GCM.
- Coffre d'identité Termux chiffré par Scrypt + AES-GCM ; clés privées non stockées en clair dans le fichier d'identité.
- Android : génération de clés ECDSA/ECDH dans Android Keystore, signatures, accord ECDH, HKDF et AES-GCM.
- Formats publics de jumelage communs Android/Termux, empreinte SHA-256 et import exigeant une approbation explicite de l'empreinte.
- Stockage Android des clés publiques approuvées chiffré et lié au contexte ; magasin Termux SQLite persistant pour les clés publiques et leur révocation.
- Anti-rejeu persistant SQLite et nonce à usage unique pour les interrogations de boîte sortante.
- Transport Termux TLS 1.2+ : réception d'enveloppes signées, staging chiffré avant accusé, boîte sortante, interrogation authentifiée et suppression d'un lot uniquement après validation d'un accusé signé correspondant.
- Client Android : envoi HTTPS, retrait authentifié des lots et envoi d'accusés signés.
- Tests source ajoutés pour les signatures, l'accord de clés, AES-GCM, jumelage, anti-rejeu, staging, accusés et transport. Ils ne sont pas encore exécutés.

### Vérification Web
- Adaptateur Android réel de recherche indépendante utilisant le moteur multi-fournisseurs existant.
- Récupération HTTPS des pages, limites de taille/délai, refus des URL avec identifiants, des destinations locales/privées et des redirections.
- Extraction d'extraits présents dans le texte réellement récupéré.
- Juge sémantique raccordé au routeur de modèles local-first ; chaque affirmation est évaluée séparément.
- Intégration dans le CORE : les évaluations disponibles sont ajoutées à la réponse et aux métadonnées de couverture.
- Une évaluation ambiguë, insuffisante ou sans deux groupes éditoriaux distincts ne devient pas une confirmation.

### Automatisations
- Ordonnanceur Android persistant pour les règles récurrentes.
- Restauration après redémarrage, annulation, date de fin, conditions déclaratives et signaux d'événements persistés.
- Une notification est la seule action actuellement exécutée par ce nouvel ordonnanceur. Les actions multi-étapes restent bloquées jusqu'à l'intégration d'un exécuteur distinct et permissionné.

### Permissions et catalogue
- Le contrôle réseau exige désormais une connectivité Android validée.
- Les permissions fichiers, actions appareil et comptes externes restent refusées par défaut.
- Catalogue 64 : 42 PARTIAL, 22 AUDIT_REQUIRED, 0 TESTED, 0 VALIDATED_ON_DEVICE.

## État des sept domaines

| Domaine | État réel | Reste bloquant |
|---|---|---|
| Synchronisation Android–Termux–PC | PARTIEL renforcé : primitives cryptographiques multiplateformes, jumelage par empreinte, trust stores, anti-rejeu persistant, files entrante/sortante et transports Android/Termux. | Le flux complet n'est pas encore relié au DATA réel : sérialisation/delta, import transactionnel, conflits, reprise, suppression/tombstones et synchronisation multi-appareils. Le jumelage doit encore être présenté dans l'interface (QR ou saisie), les paramètres AEAD doivent être initialisés dans le service de production, et l'agent PC doit être raccordé au même protocole. Aucun essai réseau réel entre les trois appareils. |
| Vision | PARTIEL : OCR PDF et images, étiquettes génériques ML Kit locales. | Pas de modèle multimodal raccordé au dialogue, pas de relations/localisation d'objets, raisonnement de scène, suivi multi-images ou analyse vidéo. |
| Vérification Web | PARTIEL renforcé et raccordé au CORE : récupération indépendante, extraits contrôlés, juge sémantique via le routeur de modèles, affichage des verdicts. | Le juge utilise le routeur de modèles ORION, pas un second évaluateur indépendant garanti. Les résultats dépendent de la disponibilité et de la qualité des pages accessibles ; les domaines/hôtes ne prouvent pas à eux seuls l'indépendance éditoriale. Il faut des tests réseau contrôlés, un second évaluateur distinct et une validation de précision. |
| Automatisations | PARTIEL renforcé : récurrences persistées, signaux conditionnels, alarmes restaurées et notifications. | Les règles ne déclenchent pas encore des workflows multi-étapes ni des actions Android/PC/Termux. Les alarmes Android restent inexactes et soumises aux restrictions du système et du constructeur. Pas de journal d'exécution complet ni de tests appareil. |
| 64 capacités | AUDIT EN COURS : 50 exigences Phase 1 + 14 Phase 2 ; 42 partielles et 22 à auditer. | Chaque capacité doit être reliée à un test comportemental positif, négatif, limite et intégration CORE. Aucun statut TESTED ou VALIDATED_ON_DEVICE n'est attribué. |
| Permissions | PARTIEL : INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED sont déclarées. Microphone, caméra et réseau sont vérifiés à l'exécution ; réseau exige NET_CAPABILITY_VALIDATED. Les accès fichiers/action/applications externes restent refusés par défaut. | Audit complet des parcours SAF et URI persistantes, révocations, notification, démarrage, Keystore et matrice Android 15 non exécuté. La caméra n'est pas déclarée ni raccordée. |
| Interface Android 15 | NON VALIDÉE. Les composants de synchronisation et d'automatisation sont des services de code, pas encore des parcours UI complets. | Aucun test instrumenté, test UI ou essai physique sur Infinix X6725 / Android 15. Stabilité, freezes, navigation, microphone, jumelage et synchronisation restent à vérifier. |

## Limites de sécurité et d'intégration à respecter

- Les clés privées Android restent dans Android Keystore ; la clé privée Termux est protégée par un coffre chiffré dont la phrase secrète doit être fournie par l'utilisateur, jamais codée en dur.
- Le jumelage ne doit jamais approuver automatiquement une nouvelle clé. L'empreinte doit être comparée par un canal distinct et confirmée.
- Le serveur HTTPS Termux nécessite un certificat valide et une configuration pare-feu. Le callback d'autorisation de la boîte sortante doit être raccordé à `OrionSyncPollAuthorizer`, au registre de confiance et au garde nonce persistant.
- `AesGcmInboxCodec` fournit le codec AES-GCM concret ; l'instance de production doit être construite avec une clé de stockage protégée. Les codecs de tests ne sont pas des codecs de production.
- La revue Web reste une aide de vérification, pas une preuve de vérité. Les verdicts INSUFFICIENT et DISPUTED doivent rester visibles comme tels.

## Validation et livraison

- Les modifications sont poussées sur la branche d'intégration uniquement.
- `main` reste inchangée ; aucun merge n'a été effectué.
- Les tests Kotlin/JUnit et Python sont ajoutés mais non exécutés dans cet environnement.
- Aucun build Gradle, APK, résultat CI, test instrumenté ou validation Android 15 n'est déclaré.
- Le code présent ne constitue pas encore une synchronisation DATA complète ni une livraison finale.

Ce rapport sépare explicitement les primitives et raccordements présents des parcours opérationnels encore à terminer.
