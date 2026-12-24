# Campagne de validation Termux & Appareil Infinix — ORION v0.5.0

Ce protocole décrit les contrôles reproductibles exécutables localement (`termux-widget/bin/orion-validate-termux --self-test`) ainsi que la check-list de vérification réelle sur smartphone Android Termux (cible **Infinix X6725**, 6 Go RAM, `arm64-v8a`).

> **Principe d'honnêteté** : les validations effectuées dans le conteneur AI Studio couvrent la logique Bash/Python/TypeScript, les contrats HTTP loopback et les replis purs. L'exécution des bibliothèques C/ARM64 natives, de `llama-server` (Qwen GGUF) et de `kiwix-serve` (archives `.zim`) doit être vérifiée physiquement sur l'appareil Termux cible.

---

## 1. Validation automatisée non destructive (POSIX / Termux)

Exécuter depuis la racine du dépôt :

```bash
bash termux-widget/bin/orion-validate-termux --self-test
```

Cette campagne vérifie automatiquement dans un bac à sable temporaire :
1. La syntaxe `bash -n` de tous les scripts `termux-widget/lib/` et `termux-widget/bin/`.
2. La compilation Python (`py_compile`) de la passerelle, du pont OSCE, du diagnostic et de la vérification appareil.
3. `orion_osce_diagnose.py --json` en lecture seule sur les **10 moteurs** (`NumPy`, `SymPy`, `SciPy`, `pandas`, `Polars`, `statsmodels`, `scikit-learn`, `OR-Tools`, `Matplotlib`, `Plotly`) avec vérification stricte `coreValidated === false`.
4. Les permissions réelles `$ORION_HOME` (`0700`) et `bridge.token` (`0600`).
5. Le cycle complet de `orion_termux_bridge.py` sur `127.0.0.1` :
   - rejet `401` sans jeton Bearer ;
   - rejet `403` sur `Origin` externe ;
   - `GET /health` et `GET /v1/status` (`coreAuthority === "ORION-CORE"`, `sequentialLock === true`) ;
   - `GET /v1/osce/diagnose` (10 moteurs, schéma `orion.osce.diagnose.v3.6.1-r2`) ;
   - `POST /v1/osce` (`matrix_operation`, `signal_processing`, `quantitative_finance`) ;
   - blocage `403` contre toute traversée de chemin statique ;
   - retour propre `503 LLM_UNAVAILABLE` lorsque `llama-server` est absent ;
   - arrêt propre sur `SIGTERM`.

---

## 2. Protocole de validation physique sur Termux (Infinix X6725 ARM64)

### Étape A — Pré-requis système Termux
```bash
pkg update && pkg upgrade -y
pkg install -y python nodejs-lts git bash curl
```
Optionnel (selon disponibilité ARM64 des paquets Termux) :
```bash
pkg install -y python-numpy python-scipy python-matplotlib
pip install --no-input sympy pandas polars statsmodels scikit-learn plotly
```

### Étape B — Installation et vérification pré-lancement
```bash
npm run build
bash termux-widget/bin/orion-install
bash termux-widget/bin/orion-diagnose --offline
python3 termux-widget/server/orion_osce_verify_device.py --json
```
Critères attendus :
- `Architecture CPU : aarch64` (`arm64-v8a`).
- Stockage libre >= `200 Mio` (ou >= `2 048 Mio` si GGUF local activé).
- Permissions `bridge.token` = `0600`.
- Campagne locale validée : `bash termux-widget/bin/orion-validate-termux --self-test`.

### Étape C — Exploitation complète et récupération
```bash
bash termux-widget/bin/orion-start
bash termux-widget/bin/orion-status
bash termux-widget/bin/orion-diagnose
bash termux-widget/bin/orion-recover
bash termux-widget/bin/orion-stop
```
Critères attendus :
- Si aucun `.gguf` / `llama-server` n'est installé : `ORION` fonctionne en mode **`CORE autonome`** sans erreur bloquante.
- Si `llama-server` est actif (`RAM >= 2 200 Mio`) : `modelReady === true`, deux requêtes concurrentes `/v1/chat/completions` retournent `200` puis `429 SEQUENTIAL_BUSY` (file stricte 1+1 respectée).
- Dans l'interface Web (onglet **Intelligence**), la section **Écosystème scientifique OSCE (3.6.1-R2)** affiche le diagnostic live des 10 moteurs remonté par `/v1/osce/diagnose`.
