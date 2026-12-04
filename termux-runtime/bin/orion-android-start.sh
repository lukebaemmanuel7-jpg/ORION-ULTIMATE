#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

BRIDGE_URL="http://127.0.0.1:8002/api/status"
MODEL_URL="http://127.0.0.1:8080/v1/models"
START_CONFIG="${HOME}/.orion/runtime-start-path"
MODEL_START_CONFIG="${HOME}/.orion/runtime-model-start-path"
BRIDGE_START_CONFIG="${HOME}/.orion/runtime-bridge-start-path"

is_up() {
  curl --silent --show-error --fail --max-time 1 "$1" >/dev/null 2>&1
}

BRIDGE_UP=false
MODEL_UP=false
is_up "$BRIDGE_URL" && BRIDGE_UP=true
is_up "$MODEL_URL" && MODEL_UP=true

if [[ "$BRIDGE_UP" == true && "$MODEL_UP" == true ]]; then
  echo "ORION bridge and local model are already active."
  exit 0
fi

START_SCRIPT=""
if [[ "$BRIDGE_UP" == true && "$MODEL_UP" == false ]]; then
  # Start only the missing model; never duplicate a healthy bridge.
  if [[ -f "$MODEL_START_CONFIG" ]]; then
    IFS= read -r configured_path < "$MODEL_START_CONFIG" || true
    if [[ -n "${configured_path:-}" && -f "$configured_path" ]]; then
      START_SCRIPT="$configured_path"
    fi
  fi
  if [[ -z "$START_SCRIPT" ]]; then
    echo "Bridge is already active but the local model is unavailable."
    echo "Configure a model-only launcher in: $MODEL_START_CONFIG"
    exit 79
  fi
elif [[ "$BRIDGE_UP" == false && "$MODEL_UP" == true ]]; then
  # Start only the missing bridge; never duplicate an active model server.
  if [[ -f "$BRIDGE_START_CONFIG" ]]; then
    IFS= read -r configured_path < "$BRIDGE_START_CONFIG" || true
    if [[ -n "${configured_path:-}" && -f "$configured_path" ]]; then
      START_SCRIPT="$configured_path"
    fi
  fi
  if [[ -z "$START_SCRIPT" ]]; then
    echo "Local model is already active but the bridge is unavailable."
    echo "Configure a bridge-only launcher in: $BRIDGE_START_CONFIG"
    exit 80
  fi
else
  if [[ -f "$START_CONFIG" ]]; then
    IFS= read -r configured_path < "$START_CONFIG" || true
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
fi

if [[ -z "$START_SCRIPT" ]]; then
  echo "No ORION runtime startup script configured."
  echo "Write its absolute path as the only line in: $START_CONFIG"
  exit 78
fi

if [[ ! -x "$START_SCRIPT" ]]; then
  echo "Configured ORION startup script is not executable: $START_SCRIPT"
  exit 77
fi

"$START_SCRIPT"

# Bounded readiness check; no retry loop can run indefinitely.
for attempt in $(seq 1 15); do
  if is_up "$BRIDGE_URL" && is_up "$MODEL_URL"; then
    echo "ORION bridge and local model ready."
    exit 0
  fi
  sleep 1
done

echo "ORION startup requested, but bridge/model readiness timed out."
exit 124
