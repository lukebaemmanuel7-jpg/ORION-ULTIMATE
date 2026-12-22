# ORION v0.4.1 — État des raccordements et ressources

## Périmètre

Branche de travail : integration/orion-v0.4.1-runtime-connectors.
Base : orion-unified-build. Les branches main et orion-unified-build ne sont pas modifiées.
L'application Android native Kotlin reste hors périmètre et en pause.

## A. Moteur d'intelligence local

- Passerelle adaptative Qwen : intégrée dans termux-widget/server/orion_qwen_gateway.py.
- Supervision llama-server : réutilise orion_qwen_supervisor.py et orion_resource_monitor.py.
- Sélection : Qwen 1.5B si RAM disponible suffisante ; Qwen 0.5B en fallback ; CORE autonome si aucun modèle ne peut être chargé.
- Repli : tentative du modèle 0.5B après échec de démarrage ou d'inférence du modèle 1.5B.
- Intégrité : SHA-256 obligatoire pour chaque GGUF avant chargement.
- Sécurité : loopback uniquement, jeton Bearer privé partagé avec la passerelle Termux, un seul modèle actif.
- Configuration : termux-widget/manifests/qwen-models.example.json. L'installateur copie uniquement l'exemple ; l'utilisateur doit créer qwen-models.json, renseigner les chemins et empreintes réels, puis appliquer chmod 600.
- Modèles et binaire llama-server : absents du dépôt et non téléchargés.
- Gestion du contexte : CORE borne l'historique, les messages et les caractères ; la passerelle accepte le format OpenAI chat. Les limites doivent être recalibrées après les essais physiques.
- Embeddings : adaptateur TypeScript, proxy loopback /v1/embeddings et reclassement sémantique RAG raccordés. Sans modèle embeddings sur le port 8083, le RAG revient au classement lexical.

## B. Connexions et perception

- Recherche Web : fournisseurs DuckDuckGo HTML et Bing RSS combinés séquentiellement par WebResearchService, évaluation de provenance/fraîcheur, puis fusion avec Wikipédia dans le moteur de recherche unifié. Les requêtes passent par /v1/research et nécessitent user_approved. Les résultats restent des extraits de moteurs de recherche : l'ouverture et la lecture approfondie des pages sources ne sont pas encore raccordées.
- Télémétrie : /v1/device expose getprop, RAM, stockage, batterie Termux:API et températures sysfs lorsque lisibles.
- Données absentes : les capteurs non accessibles sont signalés indisponibles ; aucune valeur matérielle n'est simulée.
- OCR : adaptateur Tesseract Termux raccordé pour images PNG/JPEG de 5 Mio maximum. Image temporaire supprimée après traitement. Tesseract et les langues fra/eng restent facultatifs et non installés par le paquet.
- Audio : capacités Web Speech API du navigateur conservées.
- Vision : emplacement facultatif, aucun moteur vision installé.
- OCR Android natif ML Kit : en pause avec l'application Android native.

## C. Documentation et connaissances

- 50 capacités : récupérées depuis le commit 9472e0290f623f1db65f1f254e759fb4fdd4829d.
- Matrice 14 sous-capacités : récupérée depuis le commit 6101639c772de0c449caf8291dc6ab39b989e44e.
- Source consolidée : docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md.
- 32 fiches officielles des domaines principaux : non retrouvées dans les branches et arbres consultés. Aucune fiche n'est inventée ; les lacunes restent explicites.
- Interfaces, dépendances et routes des nouveaux connecteurs documentées dans les dossiers docs/integration et les manifestes.

## D. Bibliothèque hors ligne

- Catalogue OPDS, acquisitions ouvertes, reprise, limites de taille, SHA-256 et validation de signature ZIM : intégrés.
- Lecteur natif python-libzim : adaptateur intégré et facultatif.
- Interface Kiwix : intégrée à ModulesView avec recherche catalogue, confirmation des téléchargements volumineux, recherche locale et lecture d'article.
- Archives ZIM : absentes ; aucune archive n'est téléchargée automatiquement.
- kiwix-serve : non requis par le lecteur libzim.

## Tests et limites de validation

- Tests ajoutés : sélection et fallback Qwen, supervision Qwen, surveillance des ressources, routes de recherche, Kiwix, embeddings, télémétrie et OCR, ainsi que reclassement RAG.
- Workflow GitHub Actions ajouté pour build Web, TypeScript, Vitest, compilation Python, tests Python et syntaxe shell.
- L'exécution Actions doit être consultée avant de qualifier les nouveaux tests de réussis. Une exécution sans étapes ou sans logs ne constitue pas une validation.
- Aucun essai physique Infinix X6725 / Android 15 / Termux F-Droid n'a été réalisé par cette branche.

## Règles de livraison

- Ne pas fusionner dans main sans autorisation.
- Ne pas télécharger les modèles ou les archives sans approbation explicite.
- Ne pas considérer une configuration exemple comme un moteur installé.
- Ne pas considérer une route, un adaptateur ou une fiche documentaire comme preuve de fonctionnement réel.
- Mettre à jour le registre après chaque test reproductible.
