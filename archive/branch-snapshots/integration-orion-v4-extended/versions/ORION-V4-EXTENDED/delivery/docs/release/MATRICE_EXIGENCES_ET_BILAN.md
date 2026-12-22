# ORION v0.4.0 — Matrice des exigences et bilan d’état réel

Identité canonique : **ORION — Omniscient Responsive Information & Operations Network**
Devise : **Comprendre. Anticiper. Analyser. Agir.**
Appareil cible : **Infinix X6725 / Android 15 / ARM64 / Termux F-Droid**

---

## 1. CONSTRUIT ET TESTÉ (code réel exécuté et vérifié)

- **CORE central (`src/core/OrionCore.ts`)** : autorité unique, routage séquentiel strict (**1 tâche lourde active + 1 en attente max**), journal d’audit borné sans fuite de texte utilisateur (`getAuditLog()`), évaluation en direct des **6 piliers de protection**.
- **Moteur scientifique déterministe Thoth (`src/core/OrionScienceEngine.ts`)** : arithmétique sûre (sans `eval`), statistiques descriptives, conversions physiques (température, données binaires, longueur, masse, temps, vitesse, fréquence), loi d’Ohm & puissance électrique (`U`, `I`, `R`, `P`).
- **10 domaines spécialisés officiels (`src/core/OrionSpecializedDomains.ts`)** — cycle `IDLE → ACTIVE → IDLE`, isolation d’erreurs et contrôle de permissions :
  1. Intelligence juridique *(repérage structurel de clauses, avertissement non-avis juridique)*
  2. Agriculture et alimentation *(densité, besoins d’irrigation, rotation culturelle)*
  3. Commerce et entrepreneuriat *(marge brute, seuil de rentabilité, ROI, piste de trésorerie)*
  4. Sciences du sport et performance *(allure, zones Karvonen/FCmax, régularité sommeil — **strictement sans diagnostic médical**)*
  5. Gestion des risques et continuité *(matrice probabilité × impact liée à l’état ORIONBK1)*
  6. Gestion des connaissances collectives *(doublons, provenance, fraîcheur)*
  7. Développement logiciel avancé *(validation/formatage JSON, métriques structurelles, alertes de risque statique)*
  8. Intelligence économique et analyse décisionnelle *(matrice multicritères pondérée MCDA)*
  9. Gestion des équipements et du matériel *(seuils RAM, stockage, batterie, thermique → `NORMAL`/`ECO_LOCAL`/`DEGRADED_SAFE`)*
  10. Gestion énergétique *(dimensionnement solaire autonome : batterie Wh/Ah, panneaux Wc, marge onduleur)*
- **12 groupes transversaux officiels (`src/core/OrionTransversalGroups.ts`)** :
  - **Classe A (toujours disponibles, non suspendables)** : 1, 2, 3, 4.
  - **Classe B (à la demande)** : 5, 6, 9, 10, 12.
  - **Classe C (chargés / suspendus)** : 7, 8, 11.
  - **Capteurs caméra et microphone** : strictement **OFF par défaut** (consentement explicite requis).
- **6 espaces mémoire cloisonnés (`src/core/OrionMemorySpaces.ts`)** : `personal`, `operational`, `experiential`, `knowledge`, `system`, `private_vault` (verrouillé par défaut et strictement exclu du LLM et de la recherche externe).
- **Interface majordome interactive (`src/views/IntelligenceView.tsx`, `src/views/MemoryView.tsx`)** :
  - Lanceur interactif des **10 domaines spécialisés** exécutés via `OrionCore.invokeDomain(...)` avec affichage du retour automatique à `IDLE` et des avertissements.
  - Contrôles **Activer / Suspendre** des groupes B/C (classe A verrouillée permanente) et boutons explicites **Caméra / Micro (OFF par défaut)**.
  - Affichage en direct de la **file séquentielle CORE**, des **10 règles d’interaction** et du **journal d’audit sans texte personnel**.
  - Gestion directe de la **mémoire expérientielle** (persistée localement) et du **coffre privé isolé** (jamais en clair dans `localStorage`, inclus uniquement dans l’archive chiffrée `ORIONBK1`).
- **Routage naturel étendu (`src/core/OrionSpecializedDomains.ts`)** : solaire/énergie, diagnostic matériel, seuil de rentabilité, JSON, sommeil/sport, agriculture, risque, audit des connaissances et clauses juridiques.
- **Sécurité & passerelle locale (`src/core/OrionApiAdapter.ts`, `termux-widget/`)** : loopback strict, Bearer `0600`, CORS restreint, validation `is_loopback_url()`, `sanitize_chat_payload()`, neutralisation `<donnees_non_fiables>`, gestion propre du `413` (`Connection: close` + drainage borné), sauvegardes chiffrées `ORIONBK1`.
- **Vérifications automatisées passées** :
  - `vite build` (`compile_applet`) : réussi.
  - `tsc --noEmit` (`lint_applet`) : 0 erreur.
  - Vitest : **13/13 fichiers, 103/103 tests réussis** (dont 10 scénarios fonctionnels, 12 cas exceptionnels, routage naturel étendu, 10 règles CORE et aller-retour `ORIONBK1` chiffré pour `experiential`/`private_vault`).
  - Python `unittest` (`termux-widget/tests`) : **10/10 tests réussis**.

---

## 2. PARTIELLEMENT OPÉRATIONNEL

- **Passerelle Qwen / Termux (`termux-widget/server/orion_termux_bridge.py`)** : code et cycle de vie (`install`, `start`, `stop`, `status`, `recover`, `diagnose`, `update`, `uninstall`) prêts et testés en environnement isolé ; dépend d’un vrai binaire `llama-server` et d’un fichier `.gguf` sur l’appareil.
- **Recherche documentaire et bibliothèque** : import local (texte, Markdown, CSV, JSON, XML, DOCX, XLSX, PPTX) + recherche Wikipédia FR avec consentement opérationnels ; aucune base `.zim` / Kiwix embarquée.
- **Interface vocale** : repose sur la Web Speech API du navigateur (dépend du support navigateur/appareil).
- **Intelligence juridique** : analyse structurelle déterministe opérationnelle ; l’analyse sémantique approfondie requiert Qwen actif localement.

---

## 3. NON IMPLÉMENTÉ (ressources absentes — non fabriquées)

- **32 domaines principaux officiels** : les fiches et brouillons officiels ne sont **pas présents** dans cet espace de travail. Conformément au mandat, **aucun nom, aucune mission et aucun module fictif n’a été inventé**. Fournir les fiches sources pour les intégrer fidèlement.
- **Dépôt GitHub / historique Git (`lukebaemmanuel7-jpg/ORION-ULTIMATE`, `.git`, branches/PR #77/#78, `termux-runtime/`)** : inaccessibles dans ce conteneur.
- **Application Android native** (`android-app/`, Kotlin, Keystore matériel, ML Kit OCR, intents `RUN_COMMAND` natifs).
- **Modèles IA et bases hors ligne embarqués** : `llama-server`, poids `.gguf` (`Qwen2.5-0.5B/1.5B-Instruct Q4_K_M`), `kiwix-serve` et archives `.zim`.

---

## 4. NON TESTÉ SUR APPAREIL RÉEL

- Installation et exécution réelle sur **Infinix X6725 (Android 15 / ARM64 / Termux F-Droid)**.
- Performances réelles (RAM, latence tok/s, chauffe thermique, consommation batterie) avec `Qwen2.5-1.5B-Instruct Q4_K_M` ou `0.5B`.
- Intégration native avec l’application **Termux:Widget** sur l’écran d’accueil Android 15.
