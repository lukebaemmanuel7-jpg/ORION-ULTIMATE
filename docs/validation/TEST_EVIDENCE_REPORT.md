# Archive historique de preuves — ORION-ULTIMATE Web / React / PWA

> **AVERTISSEMENT — PREUVE HISTORIQUE, PAS VALIDATION DU CANDIDAT ACTUEL.** Ce rapport décrit un workspace Web/PWA du 19 décembre 2026. Il ne couvre ni le CORE Kotlin, ni les nouveaux modules Termux, ni le candidat V3/V10 actuel. Aucun SHA de commit testé n'est consigné ici. Ne pas utiliser ces chiffres pour autoriser une livraison ou une validation future.

Date d'exécution : 2026-12-19  
Environnement : Linux / Node.js / Vitest `2.1.8` (`jsdom`) / Vite `5.4.11` / TypeScript `5.5`

## 1. Résumé d'exécution finale

**Attention :** `docs/validation/vitest-output.txt` est une autre sortie historique : elle indique 15 fichiers et 121 tests, alors que le tableau ci-dessous décrit 11 fichiers et 71 tests. Les deux exécutions ne sont pas le même run et aucun SHA de commit n'est associé. Le fichier brut est conservé séparément; cette incohérence documentaire ne doit pas être interprétée comme une preuve unifiée.

| Suite de tests | Fichier | Tests | Statut | Durée |
| --- | --- | ---: | --- | ---: |
| Mémoire intelligente | `src/test/OrionIntelligentMemory.test.ts` | 5 | RÉUSSI | 15 ms |
| Master Agent & Planificateur | `src/test/OrionMasterAgent.test.ts` | 8 | RÉUSSI | 24 ms |
| CORE, Routeur & Contraintes Infinix | `src/test/OrionCoreAndRouter.test.ts` | 8 | RÉUSSI | 26 ms |
| Recherche unifiée & Contrats React↔Termux | `src/test/OrionSearchAndTermux.test.ts` | 5 | RÉUSSI | 106 ms |
| Documents & Stockage | `src/test/OrionDocumentAndStorage.test.ts` | 8 | RÉUSSI | 66 ms |
| Sauvegardes chiffrées ORIONBK1 | `src/test/OrionDataBackup.test.ts` | 6 | RÉUSSI | 820 ms |
| Intégration bout-en-bout | `src/test/OrionIntegration.test.ts` | 1 | RÉUSSI | 182 ms |
| Consolidation (API, RAG, séquentiel, consentement, portées) | `src/test/OrionConsolidation.test.ts` | 12 | RÉUSSI | 201 ms |
| Mission Absolue (Thoth, tâches, identité, AbortSignal) | `src/test/OrionMissionAbsolue.test.ts` | 7 | RÉUSSI | 194 ms |
| Mission 1 (portées, sanitisation, URL guard, AbortSignal, backup) | `src/test/OrionMission1Audit.test.ts` | 6 | RÉUSSI | 432 ms |
| Mission 2 (sécurité défensive : URLs, API, préférences, récursion, ORIONBK1) | `src/test/OrionSecurityAudit.test.ts` | 5 | RÉUSSI | 530 ms |
| **Total** | **11 fichiers** | **71** | **71 RÉUSSIS / 0 ÉCHOUÉ** | **13,86 s** |

## 2. Compilation, typage et artefacts PWA — workspace historique uniquement

- `tsc --noEmit` (`lint_applet`) : **0 erreur** (`Linting completed successfully`).
- `npm run build` (`compile_applet`) : **réussi** (`Build succeeded - the applet is compiled`).
- Artefacts PWA vérifiés dans `dist/` :
  - `dist/manifest.webmanifest` (`short_name: "ORION"`, `display: "standalone"`, icônes `any` et `maskable` séparées).
  - `dist/sw.js` (Service Worker Workbox généré par `vite-plugin-pwa@0.21.1`).
  - `dist/pwa-192x192.png`, `dist/pwa-512x512.png`, `dist/pwa-maskable-512x512.png`, `dist/apple-touch-icon.png`.

## 3. Défauts reproduits et corrigés pendant l'audit et la consolidation

1. **Incompatibilité Vitest / Vite (`ERR_PACKAGE_PATH_NOT_EXPORTED`)** : épinglage de `vitest@2.1.8` pour Vite `5.4.11`.
2. **Normalisation des sauts de ligne Wikipédia FR** : alignement de `OrionSearchAndTermux.test.ts` sur la normalisation `\s+` de `stripHtmlTags()`.
3. **Dépendance au global `window` pour les temporisateurs** : remplacée par `globalThis.setTimeout` / `globalThis.clearTimeout`.
4. **Validation stricte des préférences stockées** : `loadPreferences()` applique une liste blanche explicite champ par champ, valide les types, le thème, les consentements et l'empreinte SHA-256 de l'ancre d'autorité.
5. **Garde-fou contre les bombes ZIP OOXML** : plafond `OFFICE_MAX_EXPANDED_BYTES = 2 Mio` + décompression unique des entrées XML dans `OrionDocumentParser.ts`.
6. **Validation de schéma lors de la restauration chiffrée** : limite `<= 4096` fichiers, plafond décompressé `MAX_PLAINTEXT_BYTES`, rejet des phrases blanches/symlinks/traversées/octets nuls, sanitisation des champs tout en préservant les champs optionnels hérités.
7. **Doublon HTTP & sécurité du jeton Bearer** : `inspectLocalRuntime()`, `TermuxQwenModelGateway` et `SyncView` partagent `isAllowedSecureEndpoint` (`OrionApiAdapter.ts`), avec confinement strict d'origine et contrôle `status: "error"` dans `checkHealth()`.
8. **Marqueur de provenance RAG manquant sur le premier extrait** : `OrionRagIndex.ts` annote désormais `[extrait #1, car. X–Y]` dès qu'un document comporte plusieurs chunks (`totalChunks > 1`).
9. **Contrôle des signatures de test** : alignement de `OrionConsolidation.test.ts` sur les contrats TypeScript exacts.
10. **Libellé obsolète « en parallèle » dans `MasterAgentView.tsx`** : corrigé pour l'exécution séquentielle par défaut (`maxParallelism = 1`), bouton **Annuler** `AbortController` et historique persisté.
11. **Thème non réactif sur `OrionOrb.tsx`** : ajout d'un `MutationObserver` sur `data-orion-theme` avec nettoyage `disconnect()`.
12. **Ordre des imports dans `OrionCore.ts`** : `ORION_IDENTITY` et `ORION_MOTTO` placés après le bloc d'imports.
13. **Fermeture des contournements de consentement (Mission 1)** : `consentGatedSearchProvider` appliqué aussi à `MasterAgent`/`MeetingView`, cache purgé à l'opt-out, et lecture mémoire filtrée par `personalMemoryEnabled`.
14. **Isolation des portées mémoire & `AbortSignal` propagé (Mission 1)** : doublons/conflits isolés par portée, `signal` propagé jusqu'aux spécialistes/retries/`WikipediaSearchProvider`, timers de timeout nettoyés, redirections chat resserrées.
15. **Durcissements sécurité Mission 2** : `toSafeExternalUrl()` appliqué sur les 4 vues rendant des liens, plafond de récursion `32` dans `OrionScienceEngine`, politique `referrer: no-referrer` dans `index.html`.

## 4. Tests qui NE PEUVENT PAS être exécutés dans cet environnement historique (`NOT RUN`)

- Mesures réelles de RAM libre, stockage, chauffe CPU et batterie sur l'**Infinix** physique.
- Communication réseau réelle avec un serveur **Termux / llama.cpp** sur `http://localhost:8080`.
- Reconnaissance et synthèse vocale audio réelles (`Web Speech API` `fr-FR`).
- Installation PWA interactive sur Android Chrome / iOS Safari et vérification hors ligne dans un navigateur réel.
- Compilation et tests **Android/Kotlin/C++ NDK** (`android-app/`, `orion-core/` non présents dans ce workspace Web).
- Inspection des branches, PR (`#12, #72, #73, #74, #76`) et issues (`#5, #27, #39, #41, #75`) sur GitHub (`.git` et `gh` absents).
- Appels réseau en direct vers `fr.wikipedia.org` (validés par mocks HTTP).

Voir les registres complets : `docs/audit/MISSION_2_SECURITE_REDTEAM.md`, `docs/audit/MISSION_1_AUDIT_CONNECTIVITE.md` et `docs/audit/MISSION_ABSOLUE_REGISTRE.md`.
