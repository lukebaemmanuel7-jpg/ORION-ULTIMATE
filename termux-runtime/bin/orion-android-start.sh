#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
CLI="${HOME}/.orion/bin/orion"
if [[ ! -x "$CLI" ]]; then
  echo "Runtime ORION unifié absent. Exécute d'abord deploy_orion_runtime.sh pour installer ~/.orion/termux-runtime et les lanceurs." >&2
  exit 78
fi
exec "$CLI" start
