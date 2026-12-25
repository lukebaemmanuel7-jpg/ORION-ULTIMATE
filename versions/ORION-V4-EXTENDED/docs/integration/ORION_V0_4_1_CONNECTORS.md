# Raccordements de la V4 étendue — état vérifiable

Ce document remplace les affirmations générales d'intégration héritées de la branche expérimentale. Les modules importés ne sont pas automatiquement des services opérationnels.

Le tableau de référence, les dépendances absentes, les éléments non raccordés et les validations en attente sont maintenus dans [ORION_V4_EXTENDED_STATUS.md](../../ORION_V4_EXTENDED_STATUS.md).

## Composants déjà ajoutés
- Passerelle Qwen adaptative et modules de supervision.
- Bibliothèque de connaissances et acquisition Kiwix/OPDS.
- Recherche Web et évaluation de preuves.
- Client TypeScript d'embeddings, proxy loopback `/v1/embeddings` et fonction de reclassement RAG hybride avec repli lexical.
- Tests d'extensions et manifestes d'exemple.

## Ce qui n'est pas encore opérationnel
- Le service Qwen adaptatif n'est pas encore intégré au démarrage/arrêt Termux V4.
- Le fichier de configuration Qwen actif et les GGUF avec leurs empreintes SHA-256 réelles ne sont pas fournis.
- Aucun moteur d'embeddings n'est installé sur le port 8083 ; le RAG hybride reste en attente de raccordement au flux CORE.
- Les modules Kiwix et Web doivent encore être branchés sur les routes et services réellement utilisés par le CORE V4.
- Les fonctions de télémétrie étendue et OCR de la branche expérimentale ne sont conservées qu'en référence de portage ; elles ne sont pas exposées par la passerelle V4 active.
- Les essais Android physiques ne sont pas réalisés.

## Règle
Une classe, une route ou un test présent dans le dépôt n'est pas une preuve de service opérationnel. Toute fonctionnalité doit être raccordée, testée localement, puis validée sur l'appareil si elle dépend d'Android/Termux.
