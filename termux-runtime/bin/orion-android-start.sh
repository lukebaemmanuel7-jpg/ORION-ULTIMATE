#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

BRIDGE_URL="http://127.0.0.1:8002/api/status"
MODEL_URL="http://127.0.0.1:8080/v1/models"
CONFIG="${HOME}/.orion/runtime-start-path"

is_up() {
  curl --silent --show-error --fail --max-time 1 "$1" >/dev/null 2>&1
}

# Idempotence: do not start a second copy if the bridge is already responding.
if is_up "$BRIDGE_URL" && is_up "$MODEL_URL"; then
  echo "ORION bridge and local model are already active."
  exit 0
fi

START_SCRIPT=""
if [[ -f "$CONFIG" ]]; then
  IFS= read -r configured_path < "$CONFIG" || true
  if [[ -n "${configured_path:-}" && -f "$configured_path" ]]; then
    START_SCRIPT="$configured_path"
  fi
fi

if [[ -z "$START_SCRIPT" ]]; then
  for candidate in \
    "$HOME/ORION_LINUX_SERVER/start-orion.sh" \
    "$HOME/ORION_LINUX_SERVER/start.sh" \
    "$HOME/ORION-ADAPTIVE-TERMUX-VALIDATION/termux-runtime/start-orion.sh" \
    "$HOME/ORION-ADAPTIVE-TERMUX-VALIDATION/termux-runtime/start.sh" \
    "$HOME/.orion/start-orion.sh"; do
    if [[ -f "$candidate" ]]; then
      START_SCRIPT="$candidate"
      break
    fi
  done
fi

if [[ -z "$START_SCRIPT" ]]; then
  echo "No ORION runtime startup script configured."
  echo "Write its absolute path as the only line in: $CONFIG"
  exit 78
fi

if [[ ! -x "$START_SCRIPT" ]]; then
  echo "Configured ORION startup script is not executable: $START_SCRIPT"
  exit 77
fi

"$START_SCRIPT"

# Wait briefly for the bridge; never spin indefinitely or spawn another copy.
for attempt in $(seq 1 15); do
  if is_up "$BRIDGE_URL"; then
    echo "ORION bridge ready."
    if is_up "$MODEL_URL"; then
      echo "Local model server ready."
    else
      echo "Bridge ready; local model server is not responding yet."
    fi
    exit 0
  fi
  sleep 1
done

echo "ORION startup requested, but bridge readiness timed out."
exit 124
