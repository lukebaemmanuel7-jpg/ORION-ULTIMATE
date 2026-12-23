# ORION OSCE v3.6.1-R1.1 — Instructions d'application

Base obligatoire : livraison **OSCE v3.6.1-R1** (commit `2f142bc39c7182bf39c30703ec946ad2e92c1378`).

```bash
cd patches
sha256sum -c SHA256SUMS.txt
cd ..
git checkout -b feat/osce-v3.6.1-r1.1 2f142bc39c7182bf39c30703ec946ad2e92c1378
for p in patches/*.patch; do
  git apply --check --whitespace=error "$p" || exit 1
done
git am patches/*.patch
```
