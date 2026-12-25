# Cartographie et consolidation intégrale — ORION-ULTIMATE (Client Web React/PWA)

Date : 2026-12-19  
Périmètre inspecté : dépôt Web React + TypeScript + Vite + Tailwind CSS v4 (`/app/applet`, version `0.4.0`).

> **Note de périmètre honnête** : Cet espace de travail contient exclusivement le client Web React/PWA (`src/`, `public/`, `vite.config.ts`, `docs/`). Les répertoires natifs `android-app/`, `orion-core/`, `termux-runtime/`, les SDK Android/NDK, `llama.cpp`, ML Kit OCR et Kiwix/ZIM ne sont pas présents dans ce dépôt et n'ont pas été fabriqués.

---

## 1. Respect de l'architecture canonique ORION

| Principe canonique | Implémentation actuelle dans ce dépôt | Statut |
|---|---|---|
| **ORION identité unique** | Un seul shell React (`src/App.tsx`), 4 thèmes (`JARVIS`, `FUTURISTE`, `MINIMALISTE`, `PERSONNALISE`), emblème orbital unique | Connecté / Testé |
| **CORE autorité centrale unique** | `OrionCore` (`src/core/OrionCore.ts`) contrôle la réponse, l'ordre de priorité (mémoire → RAG local → recherche externe consentie → passerelle modèle → fallback déterministe) et les références | Connecté / Testé |
| **Qwen = moteur linguistique local** | `TermuxQwenModelGateway` délègue à `OrionApiAdapter` sur `localhost:8080` ; aucun second CORE ni identité concurrente | Connecté / Testé (mock) |
| **Services déterministes sans LLM** | `OrionIntelligentMemory`, `OrionRagIndex`, `OrionDocumentParser`, `OrionDataBackup`, `OrionUnifiedSearchEngine`, `OrionStorage` | Connecté / Testé |
| **Spécialistes subordonnés à CORE** | `OrionMasterAgent` exécute des tâches typées sous contrôle de `OrionCore.orchestrateRequest()` | Connecté / Testé |
| **Tâches lourdes séquentielles par défaut** | `OrionMasterAgent` utilise désormais `maxParallelism = 1` par défaut (configurable explicitement jusqu'à 8) | Connecté / Testé |
| **Consentement explicite avant transfert externe** | Garde-fou `externalSearchEnabled` dans `OrionCore`, `App.tsx` (y compris test de recherche dans `ModulesView`) et `getRegisteredCapabilities()`. Garde-fou `personalMemoryEnabled` bloquant l'écriture `personal` quand désactivé | Connecté / Testé |

---

## 2. Cartographie des modules et contrats

| Module / Fichier | Rôle et contrat | Dépendances clés |
|---|---|---|
| `src/core/types.ts` | Contrats partagés : thèmes, préférences (`externalSearchEnabled`, `personalMemoryEnabled`), `OrionMemoryScope`, requêtes/réponses modèle, agent, capacités | — |
| `src/core/OrionApiAdapter.ts` | Adaptateur HTTP typé (`OrionApiResult<T>`), codes d'erreur normalisés (`INVALID_BASE_URL`, `UNAUTHORIZED`, `FORBIDDEN`, `HTTP_ERROR`, `TIMEOUT`, `NETWORK_ERROR`, `INVALID_RESPONSE`), garde-fou loopback HTTP (refuse `http://` non-loopback), `Authorization: Bearer` | `fetch`, `AbortController` |
| `src/core/OrionStorage.ts` | Persistance `localStorage`, sanitisation stricte des préférences, validation jeton Termux 32 octets Base64 URL-safe et empreinte SHA-256, `inspectLocalRuntime` & `TermuxQwenModelGateway` **réutilisant `OrionApiAdapter`** (doublon HTTP supprimé), `getRegisteredCapabilities(hasMicrophone, externalSearchEnabled)` | `OrionApiAdapter` |
| `src/core/OrionCore.ts` | Orchestrateur unique : extraction de mémoire explicite, recherche mémoire/RAG, porte de consentement `externalSearchEnabled`, routage modèle avec fallback déterministe | `OrionMasterAgent`, `OrionModelGatewayRouter` |
| `src/core/OrionMasterAgent.ts` | Planificateur déterministe et moteur DAG (`buildAgentPlan`, `createBuiltInSpecialists`, `OrionMasterAgent`) — séquentiel par défaut (`maxParallelism = 1`), détection de cycle, validation d'artefacts | `types.ts` |
| `src/core/OrionIntelligentMemory.ts` | Mémoire structurée normalisée sans accents, détection doublons & contradictions, portées `personal` / `mission` (`scope?: OrionMemoryScope`) | `types.ts` |
| `src/core/OrionRagIndex.ts` | Découpage déterministe avec chevauchement et offsets (`chunkDocument`), recherche lexicale par extrait avec marqueur de provenance `[extrait #N, car. X–Y]` (`searchDocumentPassages`) | `types.ts` |
| `src/core/OrionDocumentParser.ts` | Import sécurisé `.txt`, `.md`, `.csv`, `.json`, `.xml`, `.docx`, `.xlsx`, `.pptx` avec plafond de décompression (`OFFICE_MAX_EXPANDED_BYTES`) | `jszip` |
| `src/core/OrionUnifiedSearchEngine.ts` | Recherche distante Wikipédia FR (`fr.wikipedia.org`) avec normalisation HTML, timeout et cache | `fetch` |
| `src/core/OrionDataBackup.ts` | Export/import chiffré `ORIONBK1` (PBKDF2-SHA256 210 000 itérations + AES-256-GCM + AAD), politiques de conflit, validation du nombre de fichiers (`<= 4096`), sérialisation des préférences de consentement et des portées mémoire | Web Crypto, `jszip` |
| `src/hooks/usePWAInstall.ts` | Gestion `beforeinstallprompt`, `appinstalled`, détection mode `standalone` et iOS Safari | Web APIs |
| `src/hooks/useOnlineStatus.ts` | Suivi temps réel des événements `online` / `offline` | Web APIs |
| `src/components/PWAInstallButton.tsx` | Bouton d'installation in-app (masqué en mode standalone, guide modal iOS Safari) | `usePWAInstall`, `OrionModal` |
| `src/App.tsx` | Client unifié connectant `OrionCore`, RAG `searchDocumentPassages`, consentements mémoire/recherche, bannière hors ligne et vues | Tous les modules ci-dessus |
| `src/views/MemoryView.tsx` | Filtrage `Toutes` / `Personnelle` / `Mission`, sélecteur de portée à l'ajout, affichage discret de la portée | `OrionModal` |
| `src/views/SettingsView.tsx` | Section **Confidentialité et consentement** (interrupteurs `role="switch"`), section **PWA installable**, appairage Termux, racine d'autorité, sauvegardes `ORIONBK1` | `PWAInstallButton`, `OrionModal` |

---

## 3. Matrice honnête de maturité

Distinction stricte : **Conçu** | **Implémenté** | **Connecté** | **Testé** | **Validé sur appareil**.

| Capacité | Conçu | Implémenté | Connecté | Testé | Validé sur appareil | Notes |
|---|:---:|:---:|:---:|:---:|:---:|---|
| Architecture CORE unique | Oui | Oui | Oui | Oui | Non | Validé par tests unitaires et d'intégration |
| Adaptateur API Termux/Qwen (`OrionApiAdapter`) | Oui | Oui | Oui | Oui (mock) | Non | Requiert un bridge actif `localhost:8080` sur Termux |
| Exécution séquentielle par défaut (`MasterAgent`) | Oui | Oui | Oui | Oui | Non | `maxParallelism = 1` par défaut |
| Mémoire personnelle & mission + contradictions | Oui | Oui | Oui | Oui | Non | Compatibilité ascendante des faits sans `scope` vérifiée |
| Consentement `personalMemoryEnabled` / `externalSearchEnabled` | Oui | Oui | Oui | Oui | Non | Interrupteurs accessibles dans Paramètres + blocage effectif |
| RAG documentaire déterministe traçable | Oui | Oui | Oui | Oui | Non | Extraits avec offsets et provenance sans LLM |
| Import documentaire (texte/Office) | Oui | Oui | Oui | Oui | Non | Protection zip-bomb active |
| Recherche multi-sources Wikipédia FR | Oui | Oui | Oui | Oui (mock) | Non | Soumise à consentement explicite et disponibilité réseau |
| Sauvegarde/restauration `ORIONBK1` | Oui | Oui | Oui | Oui | Non | Compatible avec le format chiffré PBKDF2 + AES-256-GCM |
| PWA installable & mode hors ligne | Oui | Oui | Oui | Build vérifié | Non | `dist/manifest.webmanifest`, `dist/sw.js` et 4 icônes PNG générés |
| Moteur Qwen natif (`llama.cpp`) | Oui | Non (absent) | Non | Non | Non | Réservé à Termux / Android natif |
| OCR (ML Kit / Tesseract) | Oui | Non (absent) | Non | Non | Non | Non disponible dans ce runtime Web |
| Archives Kiwix / ZIM hors ligne | Oui | Non (absent) | Non | Non | Non | Non implémenté côté navigateur |
| Synchronisation distante sécurisée | Non | Non | Non | Non | Non | Non activée — aucun serveur distant configuré |
| Révocation fédérée (manifeste signé) | Oui | Partiel | Non | Non | Non | Épinglage local d'empreinte uniquement (aucun manifeste signé vérifié) |
| Exécution sur Infinix physique | Oui | N/A | N/A | Simulé | Non | À exécuter manuellement par le propriétaire |

---

## 4. Audits sécurité & performances

### Corrections appliquées dans cette consolidation
1. **Suppression du doublon HTTP** : `inspectLocalRuntime()` et `TermuxQwenModelGateway` dans `OrionStorage.ts` réutilisent désormais `OrionApiAdapter` au lieu de dupliquer `fetch` / `AbortController`.
2. **Protection du jeton Bearer** : `OrionApiAdapter` refuse tout appel `http://` vers une cible non-loopback (`localhost`, `127.0.0.1`, `[::1]`).
3. **Correction de traçabilité RAG** : le marqueur `[extrait #N, car. X–Y]` dans `OrionRagIndex.ts` est désormais ajouté dès qu'un document comporte plus d'un extrait (`totalChunks > 1`), y compris pour l'extrait #1.
4. **Sanitisation à la restauration** : `App.tsx` valide `theme` contre `ORION_THEMES` et vérifie le type `boolean` de `termuxAutoStart`, `personalMemoryEnabled` et `externalSearchEnabled` avant d'appliquer les préférences restaurées depuis `.orionbackup`.
5. **Respect du consentement partout** : `ModulesView` (`onTestSearch`) et `getRegisteredCapabilities()` respectent désormais `externalSearchEnabled` au même titre que `OrionCore`.
6. **Stabilité mobile** : `OrionMasterAgent` exécute séquentiellement par défaut (`maxParallelism = 1`) pour limiter les pics RAM/CPU sur appareil contraint (ex. Infinix).

### Risques résiduels
- **Stockage `localStorage`** : le jeton `termuxBridgeToken` et les faits mémoire sont stockés en clair dans l'origine du navigateur (protégés uniquement par l'isolation d'origine et à l'export par `ORIONBK1`). Ne pas utiliser sur un navigateur partagé non chiffré.
- **Absence de TLS sur `localhost:8080`** : le bridge Termux local utilise HTTP loopback ; l'isolation repose sur la sécurité du téléphone.
- **Limites mémoire de `localStorage`** (~5 Mio) : les gros documents ou archives Kiwix/ZIM ne peuvent pas y être stockés (une migration IndexedDB/OPFS serait nécessaire pour des corpus volumineux).
- **Branche Android native absente** : ce dépôt ne permet pas de compiler ni tester l'APK Kotlin, les scripts Termux ou l'intégration `RUN_COMMAND`.
