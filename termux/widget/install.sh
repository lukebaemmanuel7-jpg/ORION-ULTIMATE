#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
SHORTCUTS="$HOME/.shortcuts"
TASKS="$SHORTCUTS/tasks"
CONFIG_DIR="$HOME/.config/orion"
SOURCE_DIR="$(cd "$(dirname "$0")" && pwd)"

pkg install -y curl python
mkdir -p "$SHORTCUTS" "$TASKS" "$CONFIG_DIR" "$HOME/.orion_runtime/logs"

for name in orion-start orion-chat orion-stop orion-status; do
  install -m 700 "$SOURCE_DIR/$name" "$SHORTCUTS/$name"
done
install -m 700 "$SOURCE_DIR/orion-stop" "$TASKS/orion-stop"
install -m 700 "$SOURCE_DIR/orion-status" "$TASKS/orion-status"

if [ ! -f "$CONFIG_DIR/orion.env" ]; then
  cat > "$CONFIG_DIR/orion.env" <<'EOF'
# ORION Termux launcher configuration.
# Set commands to the exact startup commands used by your existing server.
ORION_ROOT="$HOME/ORION_ULTIMATE_3.0_MOBILE_READY"
ORION_API_URL="http://127.0.0.1:8002"
ORION_API_HEALTH_URL="http://127.0.0.1:8002/health"
ORION_LLM_HEALTH_URL="http://127.0.0.1:8080/health"
ORION_API_USERNAME="admin"
ORION_API_PASSWORD=""
# Example only: adapt to the real server files/commands on this phone.
ORION_LLM_START_CMD=""
ORION_API_START_CMD=""
# Optional extra control services, if your installation has explicit start commands.
ORION_CONTROL_START_CMD=""
EOF
  chmod 600 "$CONFIG_DIR/orion.env"
fi

echo "Raccourcis ORION installés dans $SHORTCUTS"
echo "Configuration à compléter : $CONFIG_DIR/orion.env"
echo "Ajoute ensuite le widget Termux:Widget à l'écran d'accueil."
echo "Ouvre ORION-CHAT pour discuter; ORION-START pour démarrer les serveurs."
