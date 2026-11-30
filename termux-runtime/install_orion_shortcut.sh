#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

SOURCE_DIR="$(cd "$(dirname "$0")" && pwd)"
SHORTCUT_DIR="$HOME/.shortcuts"
mkdir -p "$SHORTCUT_DIR"
chmod 700 "$SHORTCUT_DIR"

cat > "$SHORTCUT_DIR/ORION.sh" <<EOF
#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
if [[ -f "$HOME/.bashrc" ]]; then source "$HOME/.bashrc"; fi
cd "$SOURCE_DIR"
if [[ -z "\${ORION_LLAMA_SERVER:-}" || -z "\${ORION_GGUF_MODEL:-}" ]]; then
  echo "Configurez ORION_LLAMA_SERVER et ORION_GGUF_MODEL dans ~/.bashrc, puis relancez ORION."
  exit 2
fi
exec python "$SOURCE_DIR/start_orion_termux.py" --manage-model --web --save-conversations --data "\${ORION_DATA_ROOT:-$HOME/ORION_DATA/data}"
EOF
chmod 700 "$SHORTCUT_DIR/ORION.sh"

printf '%s\\n' "Raccourci ORION créé dans : $SHORTCUT_DIR/ORION.sh"
printf '%s\\n' "Installez/activez Termux:Widget si nécessaire, puis ajoutez son widget à l'écran d'accueil."
printf '%s\\n' "Qwen et l'interface seront démarrés à la demande; le microphone reste désactivé."
