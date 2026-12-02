# ORION — Intelligence, mémoire et vérification des preuves
Date : 2026-12-02

Branche : integration/intelligence-memory-evidence-20261202

## Réalisé dans ce lot

### Mémoire hybride
- Ajout de `OrionIntelligentMemory` dans le module Kotlin indépendant `orion-core`.
- Enregistre des faits structurés (sujet, prédicat, valeur, contenu, source, date, confiance et tags).
- Détecte les doublons et contradictions simples sur une même paire sujet/prédicat.
- Recherche hybride : embeddings si un `OrionEmbeddingProvider` concret est injecté ; sinon repli lexical déterministe.
- Expose snapshot/restore afin que l'hôte puisse raccorder la persistance DATA.

Limite importante : aucun fournisseur d'embeddings ni adaptateur de persistance DATA n'est raccordé par ce lot. Sans fournisseur, la recherche n'est pas sémantique vectorielle ; elle utilise le repli lexical.

### Vérification des sources
- Ajout de `OrionEvidenceVerifier` : pondération par catégorie de source, déduplication des groupes de publication et détection d'avis contradictoires.
- Vérifie la forme HTTP(S) des URI et impose un extrait, un éditeur et une provenance.
- Produit un verdict explicable : fortement soutenu, soutenu, disputé ou insuffisant.

Limite importante : le vérificateur évalue uniquement les éléments que le moteur de recherche lui transmet. Il ne visite pas les URLs, ne vérifie pas automatiquement l'authenticité des pages et ne prouve pas la véracité d'une affirmation.

## Validation
- Tests JUnit ajoutés : doublon/contradiction mémoire, recherche lexicale de repli, déduplication des sources syndiquées, verdict insuffisant.
- Exécution JUnit/Gradle : NOT RUN dans cet environnement (Gradle/Android SDK non disponibles).
- Compilation Kotlin complète du module : NOT RUN à ce stade.
- Intégration Android/Termux/PC : NOT DONE.
- APK et tests sur Infinix : NOT TESTED.

## Périmètre non couvert par ce commit
Ce lot ne prétend pas achever les demandes suivantes : multi-modèles réellement déployés, PDF/DOCX/XLSX/PPTX/OCR, synchronisation automatique multi-appareils, compréhension/génération d'images, analyse de données et bac à sable de programmation, catalogue exhaustif et handlers d'outils, actions Android et permissions runtime, automatisations, client PC, chiffrement du DATA actif et audits de sécurité.

Ces capacités nécessitent des fournisseurs, dépendances, adaptateurs plateforme, protocoles, tests d'intégration et validations matérielles. Elles ne sont pas considérées comme terminées par la seule présence d'interfaces ou de documents.
