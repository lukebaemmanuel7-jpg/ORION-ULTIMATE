#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
CLI="${HOME}/.orion/bin/orion"
if [[ ! -x "$CLI" ]]; then
  echo "Runtime ORION unifié absent. Exécute d'abord deploy_orion_runtime.sh pour installer ~/.orion/termux-runtime et les lanceurs." >&2
  exit 78
fi
"$CLI" start

SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
SERVER_START="$SERVER_HOME/current/bin/start.sh"
if [[ -x "$SERVER_START" ]]; then
  if "$SERVER_START"; then
    :
  else
    server_status=$?
    echo "AVERTISSEMENT: ORION SERVER n'a pas démarré (code $server_status); le runtime Termux reste actif." >&2
  fi
else
  echo "ORION SERVER non installé; le runtime Termux reste disponible et l'APK utilisera ses moteurs locaux de secours."
fi
