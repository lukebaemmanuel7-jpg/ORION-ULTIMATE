#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
umask 077

SOURCE_DIR="$(cd "$(dirname "$0")" && pwd)"
SHORTCUT_DIR="$HOME/.shortcuts"
TARGET="$SHORTCUT_DIR/ORION.sh"
if [[ -L "$SHORTCUT_DIR" ]]; then
  echo "Refus : .shortcuts ne peut pas être un lien symbolique." >&2
  exit 2
fi
mkdir -p "$SHORTCUT_DIR"
if [[ -L "$SHORTCUT_DIR" || ! -d "$SHORTCUT_DIR" ]]; then
  echo "Refus : répertoire .shortcuts non sûr." >&2
  exit 2
fi
chmod 700 "$SHORTCUT_DIR"

if [[ -L "$TARGET" ]]; then
  echo "Refus : ORION.sh existe comme lien symbolique." >&2
  exit 3
fi
if [[ -e "$TARGET" && ! -f "$TARGET" ]]; then
  echo "Refus : la cible existe et ne constitue pas un fichier régulier." >&2
  exit 3
fi
if [[ -f "$TARGET" ]] && ! grep -Fq '# ORION-MANAGED-SHORTCUT v1' "$TARGET"; then
  echo "Refus de remplacer un raccourci ORION.sh sans marqueur ORION." >&2
  echo "Renommez-le manuellement avant installation si nécessaire." >&2
  exit 4
fi

TEMP="$(mktemp "$SHORTCUT_DIR/.ORION.XXXXXX")"
trap 'rm -f -- "$TEMP"' EXIT
cat > "$TEMP" <<EOF
#!/data/data/com.termux/files/usr/bin/bash
# ORION-MANAGED-SHORTCUT v1
set -euo pipefail
ENV_FILE="$HOME/.orion-env"
if [[ -f "\$ENV_FILE" ]]; then
  # Dedicated ORION configuration only; do not source the interactive .bashrc.
  source "\$ENV_FILE"
fi
cd "$SOURCE_DIR"
if [[ -z "\${ORION_LLAMA_SERVER:-}" || -z "\${ORION_GGUF_MODEL_1_5B:-}" || -z "\${ORION_GGUF_SHA256_1_5B:-}" || -z "\${ORION_GGUF_MODEL_0_5B:-}" || -z "\${ORION_GGUF_SHA256_0_5B:-}" ]]; then
  echo "Configurez les deux modèles Qwen et leurs SHA-256 dans ~/.orion-env, puis relancez ORION."
  exit 2
fi
exec python "$SOURCE_DIR/start_orion_termux.py" --model-url "http://127.0.0.1:\${ORION_QWEN_PORT:-8080}" --adaptive-model --web --save-conversations --data "\${ORION_DATA_ROOT:-$HOME/ORION_DATA}"
EOF
chmod 700 "$TEMP"
mv -f "$TEMP" "$TARGET"
trap - EXIT

printf '%s\n' "Raccourci ORION installé ou mis à jour : $TARGET"
printf '%s\n' "Configurez ~/.orion-env, puis activez Termux:Widget et ajoutez son widget à l'écran d'accueil."
printf '%s\n' "Qwen et l'interface seront démarrés à la demande; le microphone reste désactivé."
