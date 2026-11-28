#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
PYTHON_BIN="$HOME/.orion_runtime/venv/bin/python"

[ -x "$PYTHON_BIN" ] || {
  echo "Environnement Python ORION absent. Exécute d'abord termux/widget/install.sh."
  exit 2
}

cd "$ROOT"
echo "=== ORION — vérification locale Termux ==="
echo "Python: $("$PYTHON_BIN" --version)"
echo
echo "[1/2] Vérification syntaxique..."
"$PYTHON_BIN" -m compileall -q modules api.py web_ui.py maintenance.py migrate_data.py tests
echo "Syntaxe Python : OK"
if command -v node >/dev/null 2>&1; then
  node --check web/app.js
  echo "Syntaxe JavaScript : OK"
else
  echo "Node.js absent : vérification JavaScript ignorée (optionnelle)."
fi
echo
echo "[2/2] Tests de régression..."
"$PYTHON_BIN" -m unittest discover -s tests -v
echo
echo "Tous les contrôles locaux ont réussi."
