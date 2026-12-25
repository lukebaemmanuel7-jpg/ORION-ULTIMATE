#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
CLI="${HOME}/.orion/bin/orion"
if [[ ! -x "$CLI" ]]; then
  echo "Runtime ORION absent; aucun processus arrêté." >&2
  exit 78
fi
SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
SERVER_STOP="$SERVER_HOME/current/bin/stop.sh"
server_status=0
runtime_status=0
if [[ -x "$SERVER_STOP" ]]; then
  "$SERVER_STOP" || server_status=$?
fi
"$CLI" stop || runtime_status=$?
if (( runtime_status != 0 )); then
  echo "Échec de l'arrêt du runtime ORION (code $runtime_status)." >&2
  exit "$runtime_status"
fi
if (( server_status != 0 )); then
  echo "Échec de l'arrêt d'ORION SERVER (code $server_status); le runtime ORION a bien été arrêté." >&2
  exit "$server_status"
fi
