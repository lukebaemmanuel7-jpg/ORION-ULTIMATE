#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
CLI="${HOME}/.orion/bin/orion"
if [[ ! -x "$CLI" ]]; then
  echo "Runtime ORION absent; aucun processus arrêté." >&2
  exit 78
fi
SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
SERVER_STOP="$SERVER_HOME/current/bin/stop.sh"
if [[ -x "$SERVER_STOP" ]]; then
  "$SERVER_STOP"
fi
exec "$CLI" stop
