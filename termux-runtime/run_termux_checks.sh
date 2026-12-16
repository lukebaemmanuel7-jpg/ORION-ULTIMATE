#!/data/data/com.termux/files/usr/bin/bash
# Safe local validation: syntax + unit tests; no model/data mutation.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

echo "== ORION Termux validation =="
python --version || exit 10
bash --version | sed -n "1p" || exit 11

python -c 'import sys; raise SystemExit(0 if sys.version_info >= (3, 10) else 1)' || {
  echo "Python 3.10 ou supérieur est requis." >&2
  exit 12
}

echo "[1/4] Vérification syntaxique Python"
python -m compileall -q . || exit 20

echo "[2/4] Vérification syntaxique et génération du raccourci"
for script in deploy_orion_runtime.sh install_orion_shortcut.sh install_orion_widget.sh install_orion_termux.sh run_termux_checks.sh bin/orion bin/orion-android-start.sh bin/orion-android-stop.sh; do
  bash -n "$script" || exit 30
done
TMP_HOME="$(mktemp -d)" || exit 31
OTHER_HOME=""
LINK_HOME=""
WIDGET_HOME=""
cleanup() {
  rm -rf "$TMP_HOME"
  [[ -z "$OTHER_HOME" ]] || rm -rf "$OTHER_HOME"
  [[ -z "$LINK_HOME" ]] || rm -rf "$LINK_HOME"
  [[ -z "$WIDGET_HOME" ]] || rm -rf "$WIDGET_HOME"
}
trap cleanup EXIT
HOME="$TMP_HOME" bash install_orion_shortcut.sh >/dev/null || exit 32
HOME="$TMP_HOME" bash install_orion_shortcut.sh >/dev/null || exit 33
bash -n "$TMP_HOME/.shortcuts/ORION.sh" || exit 34

# Validate the deployed-runtime Termux:Widget installer in an isolated HOME.
# Its managed shortcut has a distinct marker from the generic launcher installer.
WIDGET_HOME="$(mktemp -d)" || exit 42
mkdir -p "$WIDGET_HOME/.orion/bin"
printf '%s\n' '#!/bin/sh' 'exit 0' > "$WIDGET_HOME/.orion/bin/orion"
chmod 700 "$WIDGET_HOME/.orion/bin/orion"
HOME="$WIDGET_HOME" bash install_orion_widget.sh >/dev/null || exit 43
HOME="$WIDGET_HOME" bash install_orion_widget.sh >/dev/null || exit 44
bash -n "$WIDGET_HOME/.shortcuts/ORION.sh" || exit 45
bash -n "$WIDGET_HOME/.shortcuts/tasks/ORION-status.sh" || exit 46
bash -n "$WIDGET_HOME/.shortcuts/tasks/ORION-stop.sh" || exit 49

OTHER_HOME="$(mktemp -d)" || exit 35
mkdir -p "$OTHER_HOME/.shortcuts"
printf "%s\n" "NE PAS ECRASER" > "$OTHER_HOME/.shortcuts/ORION.sh"
if HOME="$OTHER_HOME" bash install_orion_shortcut.sh >/dev/null 2>&1; then
  echo "ERREUR: un raccourci tiers a été écrasé."
  exit 36
fi
grep -Fq "NE PAS ECRASER" "$OTHER_HOME/.shortcuts/ORION.sh" || exit 37

# The Widget installer must also preserve unmanaged user shortcuts.
mkdir -p "$OTHER_HOME/.orion/bin"
printf '%s\n' '#!/bin/sh' 'exit 0' > "$OTHER_HOME/.orion/bin/orion"
chmod 700 "$OTHER_HOME/.orion/bin/orion"
if HOME="$OTHER_HOME" bash install_orion_widget.sh >/dev/null 2>&1; then
  echo "ERREUR: le raccourci Widget tiers a été écrasé."
  exit 47
fi
grep -Fq "NE PAS ECRASER" "$OTHER_HOME/.shortcuts/ORION.sh" || exit 48

LINK_HOME="$(mktemp -d)" || exit 38
mkdir -p "$LINK_HOME/.shortcuts"
ln -s "$LINK_HOME/cible-absente" "$LINK_HOME/.shortcuts/ORION.sh" || exit 39
if HOME="$LINK_HOME" bash install_orion_shortcut.sh >/dev/null 2>&1; then
  echo "ERREUR: un lien symbolique a été remplacé."
  exit 40
fi
[[ -L "$LINK_HOME/.shortcuts/ORION.sh" ]] || exit 41

echo "[3/4] Tests unitaires"
python -m unittest discover -s tests -p 'test_*.py' -v
TEST_STATUS=$?
if [ "$TEST_STATUS" -ne 0 ]; then
  echo "RESULTAT: FAIL (tests unitaires)"
  exit "$TEST_STATUS"
fi

echo "[4/4] Validation du résultat"
echo "RESULTAT: PASS — syntaxe Python, installateur idempotent, protection des raccourcis, tests unitaires."
