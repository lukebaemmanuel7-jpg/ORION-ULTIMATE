# ORION OSCE v3.6.1-R1 — Instructions d'application

Cette livraison reconstruite est autonome et strictement basée sur le commit
de référence `48a6a40ca4677be202a577febddb5526a6a8487b` de la branche
`orion-ultimate-remix1` (`lukebaemmanuel7-jpg/ORION-ULTIMATE`).

## 1. Vérifier l'intégrité des patchs
```bash
cd patches
sha256sum -c SHA256SUMS.txt
```

## 2. Vérifier et appliquer sur un clone propre
```bash
git checkout -b feat/osce-v3.6.1-r1 48a6a40ca4677be202a577febddb5526a6a8487b
for p in patches/*.patch; do
  git apply --check --whitespace=error "$p" || exit 1
done
git am patches/*.patch
```

## 3. Validation locale (hôte de développement)
```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s termux-runtime/tests -p "test_orion_osce_*.py" -v
node termux-runtime/tests/test_osce_e2e_node_bridge.mjs
npm install
npx vitest run src/test/OrionOsce.test.ts src/test/OrionMissionAbsolue.test.ts src/test/OrionSecurityAudit.test.ts
npm run build
```

## 4. Validation manuelle non destructive dans Termux ARM64 (Infinix X6725)
Ne jamais lancer de mise à jour automatique. Exécuter d'abord en lecture seule :
```bash
python3 termux-runtime/orion_osce_diagnose.py
python3 termux-runtime/orion_osce_verify_device.py
```
Pour obtenir les sorties JSON destinées à CORE :
```bash
python3 termux-runtime/orion_osce_diagnose.py --json
python3 termux-runtime/orion_osce_verify_device.py --json
```
