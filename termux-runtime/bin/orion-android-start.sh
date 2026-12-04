#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
CLI="${HOME}/.orion/bin/orion"
if [[ ! -x "$CLI" ]]; then
  echo "Runtime ORION absent. Installe d'abord termux-runtime/bin/orion et orion_runtime.py dans ~/.orion." >&2
  exit 78
fi
exec "$CLI" start
