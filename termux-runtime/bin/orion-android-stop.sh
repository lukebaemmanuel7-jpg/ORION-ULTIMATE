#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
CLI="${HOME}/.orion/bin/orion"
if [[ ! -x "$CLI" ]]; then
  echo "Runtime ORION absent; aucun processus arrêté." >&2
  exit 78
fi
exec "$CLI" stop
