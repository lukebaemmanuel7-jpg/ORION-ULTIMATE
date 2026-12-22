#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ -z "${ORION_ADMIN_PASSWORD:-}" ]]; then
  read -r -s -p "Mot de passe administrateur ORION (12 caractères minimum) : " ORION_ADMIN_PASSWORD
  echo
  export ORION_ADMIN_PASSWORD
fi
if [[ ${#ORION_ADMIN_PASSWORD} -lt 12 ]]; then echo "Mot de passe trop court." >&2; exit 2; fi
export ORION_ADMIN_USER="${ORION_ADMIN_USER:-admin}"
export ORION_HOST=127.0.0.1 ORION_PORT=8002 PYTHONUNBUFFERED=1
exec python server.py
