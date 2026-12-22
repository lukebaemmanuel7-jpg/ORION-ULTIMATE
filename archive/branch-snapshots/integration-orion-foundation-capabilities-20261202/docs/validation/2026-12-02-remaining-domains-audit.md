# ORION — état des sept domaines prioritaires

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Réalisations ajoutées dans ce cycle

### Synchronisation Android–Termux–PC
- Android : identités ECDSA/ECDH P-256 dans Android Keystore, dérivation HKDF-SHA-256, AES-256-GCM, export/import de bundles publics avec empreinte SHA-256 et approbation explicite.
- Android : magasin persistant de pairs approuvés, chiffré et lié au contexte ; interface de jumelage manuel, export de l'identité publique et sélection du pair.
- Android : client HTTPS pour envoyer des lots, retirer la boîte sortante avec une requête signée à nonce unique, et transmettre des accusés signés.
- Android : coordinateur bidirectionnel raccordé à un adaptateur DATA qui exporte/import les mémoires structurées, mémoires portables, connaissances et historique.
- Termux/PC : identité P-256, coffre privé Scrypt + AES-GCM, trust store SQLite, anti-rejeu persistant avec expiration, garde nonce, transport TLS 1.2+, boîtes entrante/sortante chiffrées et quotas.
- Termux/PC : service exécutable `orion_sync_service.py`, jumelage par comparaison d'empreinte, traitement des lots entrants et adaptateur portable DATA AES-GCM avec fusion transactionnelle.
- Termux/PC : snapshots sortants chiffrés adressés à un pair approuvé via `--queue-outbox-for`.
- Tests source ajoutés pour ECDSA/ECDH, AES-GCM, appariement, anti-rejeu, autorisation de retrait, accusés, traitement d'inbox et stockage DATA.

### Vérification Web
- Recherche multi-fournisseurs et récupération HTTPS de pages réelles raccordées au CORE.
- Chaque affirmation candidate est vérifiée séparément avec des extraits présents dans les pages récupérées.
- Un juge sémantique raccordé au routeur de modèles évalue le soutien ou la contradiction ; les verdicts disponibles sont affichés dans la réponse.
- Les sources insuffisantes ou ambiguës ne sont pas transformées en faits confirmés.

### Automatisations
- Ordonnanceur Android persistant et restauré au redémarrage.
- Récurrences en minutes, heures, jours et semaines ; conditions EXISTS, EQUALS, NOT_EQUALS, CONTAINS et GREATER_THAN.
- Signaux système lus : pourcentage batterie, état de charge et réseau validé.
- Interface Android de création des règles et demande de permission notification avant enregistrement.

### Capacités et permissions
- La capacité Phase 2 n°13 « Initiatives et suggestions pertinentes » est maintenant raccordée au CORE et possède des tests ciblés.
- Le catalogue compte 43 PARTIAL et 21 AUDIT_REQUIRED.
- Audit statique des permissions Android 15 ajouté ; les accès non couverts restent refusés par défaut.

## État réel des sept domaines

| Domaine | État | Travail restant |
|---|---|---|
| Synchronisation Android–Termux–PC | PARTIEL avancé : jumelage cryptographique, transport bidirectionnel, snapshots DATA chiffrés, fusion et service Termux/PC. | Pas de scan QR ; les snapshots Termux/PC sortants sont encore déclenchés manuellement ; pas de détection automatique des changements ni de deltas ; limites de volume à 700 Ko ; gestion de conflits/versions et tombstones à approfondir ; configuration de certificats et tests réseau réels encore requis. |
| Vision | PARTIEL : OCR PDF et images, étiquetage général d'images. | Pas de compréhension multimodale avancée raccordée au dialogue, de relations/localisation d'objets, de raisonnement de scène, d'analyse vidéo ou de suivi multi-images. |
| Vérification Web | PARTIEL avancé et raccordé au CORE. | Le juge utilise le routeur ORION, pas un second évaluateur indépendant garanti. L'indépendance éditoriale des domaines ne peut pas être déduite du seul nom d'hôte. Il faut un second juge indépendant, des tests réseau et une évaluation de précision. |
| Automatisations | PARTIEL avancé : règles récurrentes persistées, conditions, signaux batterie/charge/réseau, notifications. | Pas encore d'orchestration multi-étapes, de déclencheurs applicatifs complets, de journal d'exécution ou d'actions appareil/PC/Termux. Alarmes Android inexactes et soumises à Doze/XOS. |
| 64 capacités | AUDIT EN COURS : 43 PARTIAL, 21 AUDIT_REQUIRED, 0 TESTED, 0 VALIDATED_ON_DEVICE. | Les 64 identifiants nécessitent chacun tests positifs, négatifs, limites et intégration CORE. Voir la matrice individuelle. |
| Permissions | AUDIT STATIQUE EFFECTUÉ : permissions limitées aux besoins raccordés ; contrôles à l'exécution et refus par défaut. | Les URI SAF, révocations pendant l'exécution, notifications et Keystore doivent encore être vérifiés par tests instrumentés Android 15. La caméra, les actions appareil et les comptes externes restent désactivés. |
| Interface Android 15 | NON VALIDÉE. Les parcours de jumelage, synchronisation et automatisation sont ajoutés. | Aucun test instrumenté ni essai physique sur Infinix X6725 / Android 15. Les freezes, retours arrière, micro, performances, permissions et synchronisation réseau doivent être testés sur l'appareil. |

## Limites de sécurité et de fidélité DATA

- Les clés privées Android restent dans Android Keystore. Termux/PC protège son identité avec Scrypt + AES-GCM.
- Le jumelage exige une approbation explicite d'une empreinte comparée par un canal distinct. Les clés privées ne sont jamais exportées.
- Les enveloppes de synchronisation sont signées ; les charges DATA sont chiffrées par ECDH/HKDF/AES-GCM ; les boîtes locales sont chiffrées au repos.
- Le service Termux exige un certificat TLS approuvé par Android et une configuration pare-feu adaptée. Aucun contournement de validation TLS n'est ajouté.
- Le dossier portable Termux/PC `OPDATA1` est un miroir chiffré séparé ; il ne migre pas automatiquement les anciens fichiers en clair d'une autre installation.
- L'historique de conversation est fusionné par contenu distinct ; des messages identiques répétés peuvent être dédupliqués. Un modèle de versions/tombstones est encore nécessaire pour une synchronisation sans perte.
- Les snapshots sont limités à 700 Ko. Le découpage en lots n'est pas encore implémenté.
- Les tests source utilisent aussi des fixtures cryptographiques de test ; elles ne sont pas des clés de production.

## Validation et livraison

- Toutes les modifications restent sur la branche d'intégration.
- `main` n'est pas modifiée ; aucun merge n'a été effectué.
- Des tests Kotlin/JUnit et Python sont ajoutés, mais ils n'ont pas été exécutés dans cet environnement.
- Aucun build Gradle, APK, résultat CI, test instrumenté ou validation sur Infinix X6725 n'est déclaré.
- Le développement a progressé, mais ORION n'est pas encore déclaré terminé.

Ce rapport distingue les composants intégrés des validations et fonctionnalités encore manquantes.
