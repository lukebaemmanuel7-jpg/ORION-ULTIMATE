# ORION V4 étendue — registre de portage

## Objectif
Cette arborescence est une copie de travail autonome de la V4 présente sur `main`. Les fichiers V4 d'origine sont conservés comme base. Les extensions issues de `integration/orion-v0.4.1-runtime-connectors` sont portées ici sans remplacer silencieusement les composants centraux.

## Extensions importées dans cette arborescence
- Brouillon maître architectural récupéré : `docs/ORION_BROUILLON_MAITRE/ORION_BROUILLON_MAITRE.md`.
- Référentiel historique de compréhension et raisonnement : `docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md` (50 capacités et 14 sous-capacités ; exigences cibles, pas preuve d'implémentation).
- Passerelle Qwen adaptative, superviseur, surveillance des ressources.
- Catalogue Kiwix/OPDS, acquisition ZIM, lecteur python-libzim facultatif et bibliothèque de connaissances.
- Recherche Web et évaluation des preuves.
- Adaptateur TypeScript d'embeddings et panneau Kiwix.
- Tests unitaires d'extensions et manifestes de dépendances.
- Passerelle expérimentale complète conservée séparément dans `termux-widget/server/extensions/orion_termux_bridge_v041_reference.py` comme référence de portage, pas comme serveur actif.

## Intégration et limites
Les modules autonomes ont été ajoutés à cette copie. Leur raccordement complet au CORE V4, aux vues React existantes et au cycle de démarrage/arrêt Termux n'est pas encore déclaré terminé. Les composants modifiés dans la branche expérimentale ne sont pas copiés par-dessus les versions V4, car plusieurs sont plus anciennes ou omettent des fonctionnalités de la V4.

En particulier :
- L'adaptateur d'embeddings dépend d'une méthode API et d'une route de passerelle compatibles. Tant que ces deux éléments ne sont pas raccordés et testés ensemble, le RAG lexical V4 reste la voie opérationnelle de référence.
- La passerelle Qwen exige un fichier actif `~/.orion/qwen-models.json`, des chemins GGUF présents et les SHA-256 réels correspondants. Le manifeste `qwen-models.example.json` est un exemple, pas une configuration active.
- Le moteur d'embeddings sur le port 8083, les fichiers GGUF, `llama-server`, les archives ZIM et les bibliothèques natives éventuelles ne sont pas fournis par ce dépôt.
- La recherche Web importée fournit des résultats/extraits de recherche ; elle ne doit pas être confondue avec une extraction et une lecture intégrale de pages.
- La télémétrie dépend des interfaces Android/Termux réellement accessibles. Toute valeur indisponible doit rester explicitement indisponible.

## Éléments historiques non récupérés
- Fiches officielles des 32 domaines principaux : 0/32 récupérées dans les sources consultées. Ne pas les reconstruire de mémoire ni les inventer.
- Sources historiques supplémentaires : récupération partielle seulement. Le référentiel 50/14 retrouvé est conservé avec sa provenance ; il ne remplace pas les 32 fiches.

## Validation
- Les tests GitHub Actions et la compilation APK sont exclus du périmètre demandé.
- Les tests unitaires Python/TypeScript et les vérifications statiques locales restent à exécuter dans un environnement cloné avec les dépendances installées.
- Les scripts Termux:Widget doivent être testés sur Android.
- Aucun test physique de cette copie n'a été réalisé sur l'Infinix X6725 / Android 15 / Termux F-Droid.
- L'application Android native reste en attente.

## Règles de sécurité
- Ne pas installer cette copie sur l'appareil tant que le raccordement et les tests locaux ne sont pas terminés.
- Ne jamais remplacer la configuration active par le manifeste exemple.
- Ne jamais inventer de SHA-256, simuler la présence d'un modèle ou d'une archive, ni présenter une dépendance absente comme installée.
- Les téléchargements de modèles et de ZIM restent soumis à consentement explicite.
- La branche de travail ne modifie pas `main`.
