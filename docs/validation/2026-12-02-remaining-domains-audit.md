# ORION — audit actualisé des sept domaines restants

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Modifications réellement intégrées dans ce cycle

- Synchronisation : les dépendances Python précédemment absentes ont été créées : identité d'appareil, épinglage persistant des clés publiques, anti-rejeu, enveloppes JSON signées versionnées, accusés de réception, boîte SQLite chiffrée par adaptateur et transport HTTPS TLS 1.2+ côté Termux. Le client Android HTTPS sortant est ajouté. Le handler ne confirme qu'après staging durable ; la séquence anti-rejeu n'est consommée qu'après ce staging.
- Vérification Web : ajout d'un pipeline de revue par affirmation. Il refuse les extraits absents du texte source, les sources originales, les évaluations ambiguës et les sources provenant de moins de deux groupes indépendants.
- Automatisations : ajout au CORE d'une politique de récurrence (minutes, heures, jours, semaines), de dates de fin et de conditions déclaratives en échec fermé.
- Permissions : la permission réseau n'est accordée que si Android indique un réseau connecté et validé ; la demande de permission notification précède désormais la programmation d'un rappel.
- Catalogue 64 capacités : correction du statut de la capacité Phase 2 n°13, conformément à son test d'audit. Répartition actuelle : 42 PARTIAL, 22 AUDIT_REQUIRED, 0 TESTED, 0 VALIDATED_ON_DEVICE.

## État des sept domaines

| Domaine | État réel | Reste bloquant |
|---|---|---|
| Synchronisation Android–Termux–PC | PARTIEL renforcé : protocole et transport Termux HTTPS, réception avec staging SQLite, trust pins persistants, anti-rejeu, client HTTPS Android. | Pas d'échange de clés intégré/confirmé par QR ou canal de confiance, pas de signature Android Keystore branchée, pas de chiffrement AEAD de production fourni au magasin SQLite, pas de réception Android ni de transport PC. Pas encore de synchronisation bidirectionnelle de DATA, résolution de conflits, reprise/rotation/révocation de bout en bout ni tests sur appareils. |
| Vision | PARTIEL : OCR PDF et image, étiquettes génériques ML Kit locales. | Pas de modèle multimodal connecté au dialogue, pas de localisation/relations d'objets, raisonnement de scène, suivi multi-images ou analyse vidéo. Les étiquettes sont des prédictions, pas une certitude. |
| Vérification Web | PARTIEL : extraction traçable et revue indépendante séparée par affirmation avec ports de récupération et de jugement sémantique. | Aucun fournisseur indépendant ni juge sémantique réel n'est raccordé dans l'application. Le pipeline est prêt à recevoir ces adaptateurs mais ne vérifie pas seul le Web en production. |
| Automatisations | PARTIEL : rappels ponctuels Android + politique CORE de récurrence et conditions. | La politique n'est pas raccordée à un ordonnanceur persistant Android/Termux/PC. Pas de déclencheurs réels, orchestration multi-étapes, reprise ni journal d'exécution de bout en bout. |
| 64 capacités | AUDIT EN COURS : 50 exigences Phase 1 + 14 Phase 2 ; 42 partielles et 22 à auditer. | Tests individuels positifs/négatifs/limites et intégration CORE manquants pour plusieurs identifiants. Aucun statut TESTED ou VALIDATED_ON_DEVICE. |
| Permissions | PARTIEL : INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED sont déclarées. Microphone, caméra et réseau sont contrôlés à l'exécution ; le réseau exige désormais NET_CAPABILITY_VALIDATED. Notifications demandées avant création du rappel. | Pas de capture caméra déclarée ou raccordée ; fichiers SAF et actions appareil restent refusés par défaut. Audit complet des URI persistantes, révocations, notifications, démarrage, Keystore et matrice Android 15 non exécuté. |
| Interface Android 15 | NON VALIDÉE : les corrections d'interface et de flux de permission sont intégrées dans le code. | Aucun test instrumenté, test UI ni essai physique sur Infinix X6725 / Android 15. Les performances, freezes, retours arrière, microphone et stabilité restent à confirmer. |

## Détails techniques de synchronisation

Le protocole Python utilise des fonctions de signature/vérification injectées : aucun algorithme de signature de test n'est présenté comme une protection de production. Les clés privées doivent être fournies par des adaptateurs protégés par plateforme. Les tests emploient un codec de démonstration uniquement ; il ne doit jamais servir en production. Le magasin exige un chiffrement authentifié fourni par l'intégrateur.

Le transport HTTPS vérifie les certificats via le contexte TLS système, interdit les redirections et borne les corps. Le serveur Termux doit être lancé avec un certificat TLS valide et protégé par le pare-feu. Le trust store persistant ne fait qu'épingler des clés publiques explicitement ajoutées ; il ne réalise pas à lui seul l'échange de clés.

## Validation et livraison

- Les modifications sont poussées sur la branche d'intégration uniquement.
- `main` reste inchangée ; aucun merge n'a été effectué.
- Les tests Kotlin/JUnit et Python ont été ajoutés, mais pas exécutés dans cet environnement.
- Aucun build Gradle, APK, résultat CI, test instrumenté ou validation Android 15 n'est déclaré.
- La présence de tests source ne vaut pas preuve qu'ils passent.

Ce rapport ne déclare pas ORION terminé. Les domaines encore bloqués sont clairement identifiés pour éviter de confondre interfaces de code et fonctionnalités réellement opérationnelles.
