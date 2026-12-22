# ORION ULTIMATE — Chantier de fusion sélective Jarvis

**Référence du chantier :** `integration/orion-jarvis-fusion`  
**Date d'ouverture :** 2026-11-10  
**Base technique :** commit ORION `55e83391d988542116568971561fa3cebffadede` (correctif génération locale avec CI réussie)  
**Décision d'architecture :** voir [ADR-001](ADR-001-JARVIS-ORION-INTEGRATION.md).

## Objectif produit

Renforcer ORION avec les composants éprouvés de Jarvis Android tout en gardant ORION comme application unique. Le résultat visé est un assistant Android local-first, vocal, documenté, fiable et adapté aux ressources du téléphone cible.

## Audit de référence

### Jarvis Android — éléments positifs constatés dans le dépôt

- Architecture Kotlin organisée par domaines : LLM, modèles, STT, TTS, audio, RAG, données et interface.
- Génération native llama.cpp et interface de chat en streaming.
- Capture audio PCM et pont Whisper.
- Synthèse vocale Android.
- Catalogue de modèles et téléchargements reprenables.
- Base de connaissances locale avec récupération BM25.
- Modèles non embarqués dans l'APK, téléchargés séparément.
- Workflow GitHub Actions dédié à la compilation native.

### Lacunes / risques à traiter avant adoption

- Modèle Whisper anglais proposé par défaut alors qu'ORION vise un usage français ; le modèle multilingue doit devenir le profil par défaut.
- Reprise HTTP à vérifier strictement : code 206, Content-Range, taille finale et validation d'intégrité ; ne jamais concaténer une réponse 200 complète à un fichier partiel.
- Gestion des erreurs, annulation et limites de génération à unifier avec le runtime ORION.
- Mémoire conversationnelle simple, à ne pas substituer à la mémoire personnelle chiffrée d'ORION.
- Formats documentaires de la base de connaissances plus limités que les ambitions documentaires d'ORION.
- Fonctionnalités de commandes Android avancées non considérées comme acquises dans ce dépôt.
- Le moteur natif Jarvis cible llama.cpp b4211 alors qu'ORION utilise b5600 : incompatibilité d'API à résoudre par adaptation, pas par duplication de runtime.
- Pas de benchmark indépendant sur l'Infinix X6725 à ce stade.

## Architecture cible

```
ORION Android (identité, interface et permissions)
        |
Orchestrateur ORION (intentions, contexte, mémoire, outils)
        |
        +-- Runtime LLM local unique (llama.cpp, version ORION)
        +-- Gestionnaire de modèles (import + catalogue + téléchargement sûr)
        +-- STT local (Whisper multilingue)
        +-- TTS Android (puis voix locale optionnelle)
        +-- RAG documentaire (BM25 + modules ORION)
        +-- Mémoire personnelle chiffrée ORION
        +-- Actions Android contrôlées et vérifiées
```

## Plan de réalisation

### Phase 0 — Sécurisation du socle (en cours)
- [x] Ouvrir une branche dédiée au chantier.
- [x] Documenter la décision d'architecture et les règles de fusion.
- [x] Conserver le correctif de délai de génération locale déjà compilé avec succès.
- [ ] Tester le nouvel APK sur l'appareil et confirmer que le verrou de génération se libère après erreur ou délai.
- [ ] Récupérer et archiver une copie complète du dépôt Jarvis et son fichier LICENSE.

### Phase 1 — Portage du moteur LLM
- [ ] Cartographier les interfaces Kotlin/JNI de Jarvis.
- [ ] Comparer les templates de chat et les règles d'arrêt.
- [ ] Porter le streaming dans le runtime llama.cpp b5600 d'ORION.
- [ ] Ajouter annulation, délais, diagnostics, limites de prompt et gestion mémoire.
- [ ] Tests de non-régression sur Qwen2.5 0.5B GGUF.

### Phase 2 — Gestionnaire de modèles
- [ ] Unifier import local et catalogue distant.
- [ ] Implémenter téléchargements reprenables stricts.
- [ ] Valider taille, format GGUF et SHA-256.
- [ ] Remplacement atomique et récupération après interruption.
- [ ] Profils adaptés aux classes de mémoire.

### Phase 3 — Voix hors ligne
- [ ] Porter le pont Whisper sans dupliquer les bibliothèques natives.
- [ ] Configurer un modèle multilingue adapté au français.
- [ ] Tester capture PCM, permissions, interruption et reprise.
- [ ] Connecter la synthèse vocale Android.
- [ ] Mesurer latence, mémoire et stabilité.

### Phase 4 — Connaissances et mémoire
- [ ] Porter le récupérateur BM25 en module indépendant.
- [ ] Connecter les passages récupérés aux prompts locaux.
- [ ] Préserver mémoire personnelle chiffrée et règles ORION.
- [ ] Ajouter provenance, limites de taille et traitement des contenus non fiables.
- [ ] Éviter les doublons de bases et de stockage.

### Phase 5 — Intégration assistant
- [ ] Relier les résultats LLM aux actions ORION existantes.
- [ ] Garder confirmation explicite et vérification pour chaque action.
- [ ] Relier documents, recherche, rappels et paramètres à l'orchestrateur unique.
- [ ] Garder le tableau de bord ORION comme interface principale.

### Phase 6 — Validation et livraison
- [ ] CI complète debug et release.
- [ ] Tests unitaires et instrumentés.
- [ ] Vérification APK, ABI, bibliothèques natives et empreinte.
- [ ] Mesures sur Infinix X6725 : démarrage, chargement modèle, tokens/s, RAM, chauffe et autonomie.
- [ ] Essai utilisateur.
- [ ] Fusion seulement après critères d'acceptation de l'ADR.

## Règles de conduite

- Ne pas modifier `main` pendant le chantier.
- Ne pas supprimer ni remplacer le runtime stable avant validation du nouveau.
- Une seule version de llama.cpp dans l'APK.
- Aucun chiffre de performance sans mesure réelle.
- Chaque étape doit produire un commit isolé, des tests et un rapport.
- Les fonctions non disponibles doivent être signalées clairement à l'utilisateur.
