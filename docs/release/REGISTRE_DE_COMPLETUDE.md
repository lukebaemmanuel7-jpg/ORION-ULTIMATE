# Registre de complétude — ORION v0.4.1 intégration

Date de mise à jour : 22 décembre 2026.
Branche : integration/orion-v0.4.1-runtime-connectors.
Statut : branche d'intégration, paquet final non régénéré.

## A. TERMINÉ DANS LE CODE — VALIDATION AUTOMATISÉE À CONFIRMER

| Élément | État |
|---|---|
| Passerelle adaptative Qwen | Code intégré ; tests ajoutés |
| Sélection 1.5B / 0.5B | Seuils adaptatifs intégrés |
| Fallback démarrage et inférence | Repli 1.5B vers 0.5B ; CORE autonome en dernier recours |
| SHA-256 GGUF | Obligatoire dans la configuration active |
| Authentification Qwen | Loopback + jeton Bearer privé |
| Recherche Web | DuckDuckGo HTML + Bing RSS + Wikipédia raccordés ; extraits et évaluation de provenance/fraîcheur |
| Télémétrie Termux | RAM, stockage, batterie et températures accessibles via API/sysfs |
| OCR Termux | Adaptateur Tesseract PNG/JPEG, temporaire et consentement explicite |
| Kiwix OPDS | Catalogue et acquisition raccordés à CORE |
| Lecteur ZIM | Adaptateur libzim facultatif raccordé |
| Embeddings | Proxy et reclassement sémantique raccordés au RAG |
| RAG lexical | Fallback conservé si embeddings indisponibles |
| Interface Kiwix | Panneau dans ModulesView |

## B. DOCUMENTATION RÉCUPÉRÉE

- Les 50 capacités historiques sont restaurées depuis le commit 9472e0290f623f1db65f1f254e759fb4fdd4829d.
- La matrice des 14 sous-capacités est restaurée depuis le commit 6101639c772de0c449caf8291dc6ab39b989e44e.
- Source : docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md.

## C. RESSOURCES EXTERNES ABSENTES

- Binaire llama-server : absent.
- GGUF Qwen 1.5B et 0.5B : absents.
- Modèle d'embeddings : absent.
- Archives ZIM : absentes.
- python-libzim : dépendance facultative, non installée par le paquet.
- Tesseract et les packs de langue français/anglais : facultatifs, non installés par le paquet.
- Moteur vision : absent.

Les manifestes et exemples de configuration ne contiennent aucun faux poids, aucune fausse empreinte et aucun téléchargement automatique.

## D. DOCUMENTATION HISTORIQUE ENCORE MANQUANTE

- 32 fiches officielles des domaines principaux : non récupérées dans les sources consultées.
- Les 32 fiches ne sont pas reconstruites à partir d'hypothèses.
- Les six fiches de lacune historiques du brouillon maître restent applicables jusqu'à récupération d'une source originale.

## E. TESTS

Tests ajoutés sur la branche :
- Vitest : test du reclassement sémantique et du fallback lexical.
- Python : tests du gateway Qwen, des routes passerelle, Kiwix, Web, embeddings, OCR et télémétrie.
- Shell : vérification de syntaxe incluse dans le workflow GitHub Actions.

État des tests : ne pas annoncer de réussite globale tant que les exécutions GitHub Actions n'ont pas terminé avec des étapes et des journaux exploitables. Les tests historiques 121/121 Vitest et 10/10 Python appartiennent à l'état v0.4.0 rapporté avant cette intégration et ne valident pas les nouveaux ajouts.

## F. VALIDATION PHYSIQUE

- Infinix X6725 / Android 15 / ARM64 : non testé.
- Termux F-Droid : non testé physiquement.
- Termux:Widget natif : non testé physiquement.
- Batterie, températures, mémoire et stockage réels : à mesurer sur appareil.
- Première installation propre et récupération après interruption : à exécuter sur appareil.

## G. LIVRAISON

- La branche d'intégration contient les nouveaux fichiers et raccordements.
- Le paquet v0.4.0 existant n'inclut pas automatiquement les changements de cette branche.
- Un nouveau paquet v0.4.1 ne doit être produit qu'après validation des tests et génération d'un manifeste SHA-256 actualisé.
- main et orion-unified-build restent inchangées.

## H. HORS PÉRIMÈTRE

- L'application Android native Kotlin / Keystore / ML Kit reste en pause, conformément à la décision de périmètre.
