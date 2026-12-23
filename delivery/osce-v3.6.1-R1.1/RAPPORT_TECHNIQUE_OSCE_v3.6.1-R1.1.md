# ORION OSCE v3.6.1-R1.1 — Rapport technique de livraison

- Base R1 : `2f142bc39c7182bf39c30703ec946ad2e92c1378` (branche locale `feat/osce-v3.6.1-r1.1`)
- Environnement de validation : Linux `x86_64`, Python `3.11.2`, Node `v22.24.0`, TypeScript `5.9.3`, Vitest `2.1.8`
- Modifications `/app/applet` : **Aucune**
- Modifications Android / APK / Gradle / `app/` : **Aucune**
- Push GitHub : **Non effectué** (authentification en écriture absente)

## 4 patchs atomiques (0006–0009)
- `0006` : `termux-runtime/orion_osce_bridge.py` — lecture `stdin` bornée ligne par ligne, validation AST SymPy (exposants/profondeur/attributs/virgules), timeout optionnel SymPy, rejet matrices 1D/mixtes, validation stricte `records` et régression multivariée, statuts OR-Tools exacts, codes d'erreur normalisés.
- `0007` : `src/core/OrionScienceEngine.ts` — rejet `exitCode === null`, liste blanche `executionMode`, contrôle `durationMs >= 0`, finitude de `output`, cohérence provenance native, durcissement `validateAndCertifyResult()`, timeout autonome et `AbortSignal` dans `executeViaBridge()`, alignement strict des validations TS/Python (octets UTF-8, cycles JSON, rejet `null`/`""`/`boolean`). Thoth intact.
- `0008` : `src/core/OrionCore.ts` — enregistrement `engine-osce` dans `lifecycleManager`, route d'audit `osce-scientific`, injection optionnelle `osceBridgeTransport`, méthode `executeOsceTask()` gouvernée par `applyResourcePolicy()` et certifiée exclusivement par `validateAndCertifyResult()` (sans appel Qwen, `respond()`/Thoth inchangé).
- `0009` : `src/test/OrionOsce.test.ts` et `termux-runtime/tests/test_orion_osce_bridge.py` — tests ciblés de sécurité, délais, validation stricte, statuts OR-Tools et intégration `OrionCore.executeOsceTask()`.

## Résultats
- Python `unittest` OSCE : **24 exécutés — 18 réussis, 6 ignorés explicitement** (`numpy`, `sympy`, `scipy`, `pandas`, `statsmodels`, `ortools` absents sur cet hôte).
- Node → Python e2e : **6/6 réussis** (`PYTHON_FALLBACK_PURE`, `coreValidated=false`).
- Vitest ciblé (`OrionOsce`, `OrionMissionAbsolue`, `OrionSecurityAudit`, `OrionCoreAndRouter`) : **49/50 réussis** (seul échec : `OrionCoreAndRouter.test.ts:126` préexistant).
- Vitest complet : **6 failed | 33 passed (39)**, **10 failed | 256 passed (266)** — **+6 réussis, 0 nouvelle erreur**.
- `tsc --noEmit` : **33 erreurs** (strictement identiques aux 33 préexistantes de R1, **0 nouvelle erreur**).
- `vite build` : **réussi**.
