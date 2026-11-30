# ORION — Partie III, moteurs 15 à 22

**Branche de travail :** `architecture/adaptive-multiplatform-core-v2`  
**PR :** #12, conservée en brouillon.  
**Règle :** un seul CORE Kotlin/JVM; les adaptateurs de plateforme ne doivent pas créer une seconde identité ORION.

## Point 15 — Vision Engine

- Ajout de `OrionVisionEngine` au CORE partagé : validation de signatures PNG/JPEG/WebP, limite de 12 Mio, limites de blocs/texte, validation des coordonnées OCR et états explicites.
- Ajout de l'adaptateur Android ML Kit Latin OCR. Décodage borné à 4 millions de pixels, rejet des images excessives, délai maximal configurable, exécution interdite sur le thread principal.
- Le niveau de confiance est nullable lorsque le fournisseur ne le fournit pas; aucune confiance fictive n'est attribuée.
- **PARTIAL :** aucun fournisseur d'interprétation sémantique multimodale n'est encore raccordé et l'écran conversationnel n'appelle pas encore ce moteur.

## Point 16 — Translation Engine

- Conservation du service partagé `OrionTranslationService`, du dictionnaire FR↔EN explicitement partiel et de l'adaptateur Android ML Kit existant.
- Correction du découpage fournisseur : priorité aux frontières de phrases/mots sans perte de caractères.
- Suppression de la troncature silencieuse des réponses fournisseur; une sortie vide ou dépassant la limite devient `UNSUPPORTED`.
- **PARTIAL :** validation d'intégration Termux et parcours vocal/document complet non exécutés.

## Point 17 — Planning Engine

- Ajout de `OrionPlanningEngine` : tâches bornées, priorités, durées, échéances, dépendances, détection de cycles et propagation des dépendances annulées/bloquées.
- Le moteur produit un calendrier prévisionnel déterministe sans déclencher de rappel, d'événement calendrier ni d'action.
- **PARTIAL :** stockage durable, synchronisation calendrier et adaptateurs Android/Termux ne sont pas raccordés.

## Point 18 — Communication Engine

- Ajout de `OrionCommunicationEngine` : validation du destinataire selon le canal, message borné, permission revalidée, confirmation unique et expirante, annulation et échec explicite.
- Une nouvelle demande invalide l'ancienne confirmation; aucune transmission n'a lieu au stade de préparation.
- **PARTIAL / UNAVAILABLE :** aucun adaptateur d'envoi SMS/WhatsApp/e-mail n'est raccordé. Le moteur refuse de simuler un envoi.

## Point 19 — Search Engine

- Réutilisation du `WebSearchClient` Android relié à `WebResearchService`, avec résultats multi-fournisseurs, canonicalisation HTTPS, filtrage de résultats, déduplication, classement, cache et évaluation de fraîcheur/provenance.
- La recherche locale continue d'utiliser le dépôt universel de mémoire.
- Aucun téléchargement automatique de pages arbitraires n'est ajouté; un résultat de recherche reste une donnée non fiable et n'est pas récupéré automatiquement.
- **PARTIAL :** recherche Web réelle et hors-ligne non testée sur appareil dans cette évolution.

## Point 20 — Learning Engine

- Ajout de `OrionLearningEngine` : validation provenance/URL/horodatages, empreinte SHA-256, niveau de corroboration indicatif et sélection explicite ou auto-save activé.
- Ajout de l'adaptateur Android `AndroidOrionLearningMemorySink` vers le domaine KNOWLEDGE chiffré du dépôt universel commun.
- La corroboration est présentée comme un signal de provenance, jamais comme une preuve de vérité.
- **PARTIAL :** le parcours UI d'approbation et le réglage persistant d'auto-save ne sont pas encore raccordés.

## Point 21 — Security Engine

- Durcissement de `OrionSkillExecutionCoordinator` : toute exception de l'adaptateur de permissions est désormais traitée comme un refus, au moment de la demande et à nouveau avant l'exécution.
- Le moteur de communication exige une confirmation séparée, revalide la permission et expire les demandes.
- Les mécanismes existants de chiffrement, Keystore, mémoire portable, contrôle d'intégrité et approbation de fédération restent la base commune.
- **PARTIAL :** audit d'exécution complet et tests instrumentés Android/Termux non réalisés.

## Point 22 — Device Manager

- Extension du broker adaptatif aux architectures CPU déclarées; alias normalisés ARM64/AArch64, ARM32, x86 et x86_64.
- Le catalogue transmet désormais les architectures prises en charge au broker au lieu d'appliquer un filtre brut incompatible avec les alias.
- Refus du chargement GGUF dès l'état thermique Android sévère (niveau 3) ou critique.
- Correction du chemin de chargement Android : un modèle refusé par le broker retourne un état indisponible au lieu de provoquer une exception qui pourrait faire tomber la conversation.
- **PARTIAL :** accélération GPU/NPU, calibrage thermique/mémoire réel et validation sur Infinix X6725 restent à faire.

## Corrections transversales examinées

- Export ZIP et ZIP chiffré : protection contre les destinations dont le parent est un lien symbolique redirigé vers la racine des données; tests de régression ajoutés.
- Politique thermique Kotlin et Python alignée sur le seuil ECO/sévère.
- Le broker reconnaît le joker de plateforme sans sensibilité à la casse.
- Le consentement distinct à la synchronisation des suppressions est désormais représenté dans `OrionSyncConsent`.

## Validation — état réel

- **CODE MODIFIÉ :** oui, directement sur la branche de travail.
- **EXAMINATION STATIQUE :** effectuée sur les sources et les contrats cités; corrections supplémentaires appliquées pendant la réexamination.
- **TESTS UNITAIRES : NOT RUN.**
- **COMPILATION Kotlin/JVM : BLOCKED.**
- **COMPILATION Android/NDK : BLOCKED.**
- **TESTS Python/Termux : BLOCKED.**
- **Infinix X6725 / Android 15 : NOT TESTED.**
- **Envoi réel de communications : NOT IMPLEMENTED.**
- **Vision sémantique multimodale : NOT IMPLEMENTED.**
- **Planning persistant / calendrier : NOT IMPLEMENTED.**
- **Fédération chiffrée en transport réel : NOT IMPLEMENTED.**

Les workflows GitHub Actions de la branche échouent avant l'exécution des étapes : les jobs retournent `steps = null` et `logs_url = null`; aucun runner n'a fourni de journal de compilation/test. Ce résultat ne constitue pas un échec de compilation et ne peut pas être présenté comme une réussite. La PR reste en brouillon et n'est pas fusionnée.
