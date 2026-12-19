#!/data/data/com.termux/files/usr/bin/bash
# Install the ORION launcher and control shortcuts for Termux:Widget.
set -euo pipefail
umask 077
ORION_BIN="$HOME/.orion/bin/orion"
SHORTCUTS="$HOME/.shortcuts"
TASKS="$SHORTCUTS/tasks"
[[ -x "$ORION_BIN" ]] || { echo "Installez d'abord ORION avec deploy_orion_runtime.sh." >&2; exit 2; }
for path in "$SHORTCUTS" "$TASKS"; do
  if [[ -L "$path" || ( -e "$path" && ! -d "$path" ) ]]; then
    echo "Répertoire de raccourcis non sûr : $path" >&2; exit 3
  fi
  mkdir -p "$path"; chmod 700 "$path"
done
# Preflight every target before replacing any managed shortcut.
for target in "$SHORTCUTS/ORION.sh" "$TASKS/ORION-status.sh" "$TASKS/ORION-stop.sh"; do
  if [[ -L "$target" || ( -e "$target" && ! -f "$target" ) ]]; then
    echo "Cible de raccourci non sûre : $target" >&2; exit 4
  fi
  if [[ -f "$target" ]] && ! grep -Fq "ORION-WIDGET-MANAGED v1" "$target"; then
    echo "Raccourci existant non géré par ORION; conservation : $target" >&2; exit 5
  fi
done
write_managed() {
  local target="$1" body="$2" marker="$3"
  if [[ -L "$target" || ( -e "$target" && ! -f "$target" ) ]]; then
    echo "Cible de raccourci non sûre : $target" >&2; return 1
  fi
  if [[ -f "$target" ]] && ! grep -Fq "$marker" "$target"; then
    echo "Raccourci existant non géré par ORION; conservation : $target" >&2; return 1
  fi
  local tmp
  tmp="$(mktemp "$(dirname "$target")/.orion-widget.XXXXXX")"
  if ! printf '%s\n' "$body" > "$tmp"; then rm -f -- "$tmp"; return 1; fi
  chmod 700 "$tmp"
  if ! mv -f -- "$tmp" "$target"; then rm -f -- "$tmp"; return 1; fi
}
write_managed "$SHORTCUTS/ORION.sh" "$(cat <<'EOF'
#!/data/data/com.termux/files/usr/bin/bash
# ORION-WIDGET-MANAGED v1
set -euo pipefail
exec "$HOME/.orion/bin/orion" start
EOF
)" "ORION-WIDGET-MANAGED v1"
write_managed "$TASKS/ORION-status.sh" "$(cat <<'EOF'
#!/data/data/com.termux/files/usr/bin/bash
# ORION-WIDGET-MANAGED v1
set -euo pipefail
mkdir -p "$HOME/.orion"
STATUS_FILE="$HOME/.orion/widget-status.json"
if "$HOME/.orion/bin/orion" status > "$STATUS_FILE" 2>&1; then
  if command -v termux-toast >/dev/null 2>&1; then termux-toast "ORION : état enregistré"; fi
else
  result=$?
  if command -v termux-toast >/dev/null 2>&1; then termux-toast "ORION : échec du contrôle d'état ($result)"; fi
  exit "$result"
fi
EOF
)" "ORION-WIDGET-MANAGED v1"
write_managed "$TASKS/ORION-stop.sh" "$(cat <<'EOF'
#!/data/data/com.termux/files/usr/bin/bash
# ORION-WIDGET-MANAGED v1
set -euo pipefail
"$HOME/.orion/bin/orion" stop
if command -v termux-toast >/dev/null 2>&1; then termux-toast "ORION arrêté"; fi
EOF
)" "ORION-WIDGET-MANAGED v1"
echo "Raccourcis ORION installés dans $SHORTCUTS et $TASKS."
echo "Dans Android, ajoutez le widget Termux:Widget à l'écran d'accueil."
echo "Le raccourci ORION démarre le runtime au premier plan; gardez sa session Termux active."
