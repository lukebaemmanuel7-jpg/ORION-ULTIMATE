#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail

SHORTCUTS="$HOME/.shortcuts"
TASKS="$SHORTCUTS/tasks"
CONFIG_DIR="$HOME/.config/orion"
RUNTIME="$HOME/.orion_runtime"
SOURCE_DIR="$(cd "$(dirname "$0")" && pwd)"

pkg install -y curl python
mkdir -p "$SHORTCUTS" "$TASKS" "$CONFIG_DIR" "$RUNTIME/logs" "$RUNTIME/pids"

for name in orion-start orion-chat orion-stop orion-status; do
  install -m 700 "$SOURCE_DIR/$name" "$SHORTCUTS/$name"
done
install -m 700 "$SOURCE_DIR/orion-stop" "$TASKS/orion-stop"
install -m 700 "$SOURCE_DIR/orion-status" "$TASKS/orion-status"

ROOT_CANDIDATE=""
for candidate in \
  "$HOME/storage/downloads/ORION-ULTIMATE-3.0-TERMUX/ORION-ULTIMATE-3.0-TERMUX" \
  "$HOME/ORION_ULTIMATE_3.0_MOBILE_READY" \
  "$HOME/storage/shared/Download/ORION-ULTIMATE-3.0-TERMUX/ORION-ULTIMATE-3.0-TERMUX"; do
  if [ -f "$candidate/server.py" ] && [ -f "$candidate/brain.py" ]; then
    ROOT_CANDIDATE="$candidate"
    break
  fi
done

if [ ! -f "$CONFIG_DIR/orion.env" ]; then
  cat > "$CONFIG_DIR/orion.env" <<EOF
# Configuration locale ORION — fichier privé.
ORION_ROOT="${ROOT_CANDIDATE:-$HOME/storage/downloads/ORION-ULTIMATE-3.0-TERMUX/ORION-ULTIMATE-3.0-TERMUX}"
ORION_API_URL="http://127.0.0.1:8002"
ORION_API_HEALTH_URL="http://127.0.0.1:8002/health"
ORION_LLM_HEALTH_URL="http://127.0.0.1:8080/health"
ORION_UI_URL="http://127.0.0.1:8788/"
ORION_LLM_BIN=""
ORION_MODEL_PATH=""
ORION_API_USERNAME="admin"
EOF
  chmod 600 "$CONFIG_DIR/orion.env"
fi

echo "Raccourcis installés dans : $SHORTCUTS"
if [ -n "$ROOT_CANDIDATE" ]; then
  echo "Projet détecté : $ROOT_CANDIDATE"
else
  echo "Projet non détecté automatiquement. Vérifie ORION_ROOT dans $CONFIG_DIR/orion.env."
fi
echo "Ajoute le widget Termux:Widget à l'écran d'accueil."
echo "Utilise ORION-START pour démarrer les services et ouvrir l'interface."
echo "Les secrets ne sont pas écrits dans ce fichier : le mot de passe sera demandé au moment de la connexion."
