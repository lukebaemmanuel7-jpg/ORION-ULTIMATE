#!/data/data/com.termux/files/usr/bin/bash
# Safe local validation: syntax + unit tests; no model/data mutation.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

echo "== ORION Termux validation =="
python --version || exit 10
bash --version | sed -n "1p" || exit 11

echo "[1/4] Vérification syntaxique Python"
python -m compileall -q . || exit 20

echo "[2/4] Vérification syntaxique et génération du raccourci"
bash -n install_orion_shortcut.sh || exit 30
TMP_HOME="$(mktemp -d)" || exit 31
trap 'rm -rf "$TMP_HOME"' EXIT
HOME="$TMP_HOME" bash install_orion_shortcut.sh >/dev/null || exit 32
HOME="$TMP_HOME" bash install_orion_shortcut.sh >/dev/null || exit 33
bash -n "$TMP_HOME/.shortcuts/ORION.sh" || exit 34
OTHER_HOME="$(mktemp -d)" || exit 35
mkdir -p "$OTHER_HOME/.shortcuts"
printf "%s\n" "NE PAS ECRASER" > "$OTHER_HOME/.shortcuts/ORION.sh"
if HOME="$OTHER_HOME" bash install_orion_shortcut.sh >/dev/null 2>&1; then
  echo "ERREUR: un raccourci tiers a été écrasé."
  exit 36
fi
grep -Fq "NE PAS ECRASER" "$OTHER_HOME/.shortcuts/ORION.sh" || exit 37
rm -rf "$OTHER_HOME"

echo "[3/4] Tests unitaires"
python -m unittest discover -s tests -p 'test_*.py' -v
TEST_STATUS=$?
if [ "$TEST_STATUS" -ne 0 ]; then
  echo "RESULTAT: FAIL (tests unitaires)"
  exit "$TEST_STATUS"
fi

echo "[4/4] Validation du résultat"
echo "RESULTAT: PASS — syntaxe Python, installateur et raccourci généré, tests unitaires."
