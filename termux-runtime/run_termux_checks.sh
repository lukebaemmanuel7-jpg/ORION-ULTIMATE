#!/data/data/com.termux/files/usr/bin/bash
# Safe local validation: syntax + Python unit tests; no model/data mutation.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

echo "== ORION Termux validation =="
python --version || exit 10
bash --version | head -n 1 || exit 11

echo "[1/3] Vérification syntaxique Python"
python -m compileall -q . || exit 20

echo "[2/3] Vérification syntaxique du raccourci"
bash -n install_orion_shortcut.sh || exit 30

echo "[3/3] Tests unitaires"
python -m unittest discover -s tests -p 'test_*.py' -v
TEST_STATUS=$?
if [ "$TEST_STATUS" -ne 0 ]; then
  echo "RESULTAT: FAIL (tests unitaires)"
  exit "$TEST_STATUS"
fi

echo "RESULTAT: PASS — syntaxe Python, syntaxe Bash et tests unitaires."
