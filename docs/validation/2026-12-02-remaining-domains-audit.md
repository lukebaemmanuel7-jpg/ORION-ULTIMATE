# ORION — audit de clôture des domaines restants

Date : 2026-12-02
Branche : `integration/orion-foundation-capabilities-20261202`

## Modifications réellement intégrées dans ce cycle

- Messagerie : retrait du bouton microphone placé dans le compositeur de conversation. L'accès vocal reste dans le module Assistant vocal de l'accueil, conformément à la séparation d'interface demandée.
- Rappels : le rappel n'est plus créé avant l'autorisation Android 13+ de notifications. Le brouillon (titre et délai) est conservé pendant la demande de permission ; il est programmé après accord et explicitement abandonné avec un message si l'autorisation est refusée.
- Permissions : fusion du traitement de la nouvelle permission de notification avec le callback microphone déjà existant. Un seul `onRequestPermissionsResult` demeure dans MainActivity.

## État des sept domaines — sans gonfler artificiellement les statuts

| Domaine | État vérifié dans le dépôt | Conclusion |
|---|---|---|
| Synchronisation Android–Termux–PC | Un handler Python de réception existe et délègue à `orion_federation`, `orion_sync_protocol` et `orion_sync_inbox`. Ces trois modules ne figurent pas dans l'arbre Git de cette branche ; aucun transport Android/PC complet n'est présent. | BLOQUANT — non terminé. Le handler isolé ne constitue pas un protocole utilisable. |
| Vision | Import PDF avec OCR Latin et analyse d'images par OCR + étiquettes ML Kit. Les originaux ne sont pas conservés et les étiquettes sont des prédictions génériques. | PARTIEL — pas de compréhension conversationnelle de scènes, objets localisés ou raisonnement multi-images. |
| Vérification Web | Extraction bornée et classe `OrionIndependentClaimReview` : revue séparée par affirmation, contrôle que l'extrait existe dans le texte récupéré, rejet de la source d'origine, du jugement ambigu et des groupes syndiqués. Le fournisseur de preuves et le juge sémantique sont des ports abstraits, non raccordés à un fournisseur réseau ni à un modèle réel dans l'application. | PARTIEL — le contrat de vérification existe, mais il n'est pas opérationnel de bout en bout. |
| Automatisations | Rappels ponctuels locaux avec AlarmManager ; une politique CORE définit aussi les récurrences minutes/heures/jours/semaines et les conditions déclaratives. | PARTIEL — la politique de récurrence/conditions n'est pas raccordée à un ordonnanceur Android/Termux/PC ; pas d'exécution conditionnelle durable ni d'orchestration multi-étapes de bout en bout. |
| 64 capacités | Le catalogue conserve 50 + 14 exigences et les statuts PARTIAL/AUDIT_REQUIRED. Les statuts TESTED et VALIDATED_ON_DEVICE ne sont pas attribués sans preuve. | NON TERMINÉ — audit et tests individuels restent nécessaires. |
| Permissions | Microphone contrôlé au moment de l'action ; caméra contrôlée par le checker mais aucune capture caméra n'est raccordée ; accès fichiers/écriture, actions système et comptes externes restent refusés par défaut. Réseau vérifié selon la connectivité active. | PARTIEL — revue manifeste/runtime/SAF/Keystore et matrice d'essais Android 15 incomplète. |
| Interface Android 15 | Bouton micro retiré de la conversation ; parcours vocal séparé. Le flux d'autorisation notification a été corrigé pour éviter de programmer un rappel avant le consentement. | NON VALIDÉ — aucun test instrumenté ni test sur Infinix X6725 exécuté. |

## Points de blocage techniques à lever avant livraison

1. Rétablir les trois dépendances Python de synchronisation absentes, définir le transport HTTPS sortant et entrant pour Android et PC, puis tester l'échange de clés, l'épinglage, la rotation/révocation, anti-rejeu, conflits, reprise et restauration.
2. Ajouter une couche de perception structurée et un juge visuel conversationnel, sans confondre les étiquettes ML Kit avec une reconnaissance certaine.
3. Brancher `OrionIndependentClaimReview` à un fournisseur de recherche indépendante et à un juge sémantique réel ; chaque affirmation candidate doit être évaluée isolément, source par source, avant agrégation.
4. Raccorder `OrionAutomationPolicy` à un ordonnanceur persistant, définir les déclencheurs autorisés, leur reprise après redémarrage, leurs conditions d'annulation et leurs confirmations utilisateur ; ne pas introduire d'écoute permanente.
5. Construire une matrice de tests traçable pour les 64 identifiants, avec tests positifs, négatifs, limites, permissions et intégration CORE.
6. Tester les chemins de permission Android 15 : accord, refus, refus permanent, révocation dans Paramètres, absence de caméra, notifications désactivées, URI SAF persistante et restauration.
7. Exécuter Gradle/JUnit, tests Python, build APK, tests UI/instrumentés et validation physique sur l'appareil cible.

## Validation de ce cycle

- Modifications poussées sur la branche d'intégration uniquement.
- Aucun changement ni merge vers `main`.
- La compilation, les tests Kotlin/JUnit, les tests Python et la validation Android 15 ne sont pas revendiqués : ils n'ont pas été exécutés dans cet environnement.
- Les statuts du catalogue des 64 capacités ne sont pas artificiellement promus.

Ce rapport est un état d'audit, pas une déclaration de livraison finale.
