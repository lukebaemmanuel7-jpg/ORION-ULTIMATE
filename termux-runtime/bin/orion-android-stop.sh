#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

CONFIG="${HOME}/.orion/runtime-stop-path"
STOP_SCRIPT=""

if [[ -f "$CONFIG" ]]; then
  IFS= read -r configured_path < "$CONFIG" || true
  if [[ -n "${configured_path:-}" && -f "$configured_path" ]]; then
    STOP_SCRIPT="$configured_path"
  fi
fi

if [[ -z "$STOP_SCRIPT" ]]; then
  for candidate in \
    "$HOME/ORION_LINUX_SERVER/stop-orion.sh" \
    "$HOME/ORION_LINUX_SERVER/stop.sh" \
    "$HOME/ORION-ADAPTIVE-TERMUX-VALIDATION/termux-runtime/stop-orion.sh" \
    "$HOME/ORION-ADAPTIVE-TERMUX-VALIDATION/termux-runtime/stop.sh" \
    "$HOME/.orion/stop-orion.sh"; do
    if [[ -f "$candidate" ]]; then
      STOP_SCRIPT="$candidate"
      break
    fi
  done
fi

if [[ -z "$STOP_SCRIPT" ]]; then
  echo "No graceful ORION shutdown script configured."
  echo "Write its absolute path as the only line in: $CONFIG"
  exit 78
fi

if [[ ! -x "$STOP_SCRIPT" ]]; then
  echo "Configured ORION shutdown script is not executable: $STOP_SCRIPT"
  exit 77
fi

"$STOP_SCRIPT"
echo "ORION shutdown command completed."
