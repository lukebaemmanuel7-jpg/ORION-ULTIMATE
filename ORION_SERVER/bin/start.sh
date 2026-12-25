#!/usr/bin/env bash
set -euo pipefail

SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
CURRENT_DIR="$SERVER_HOME/current"
APP_DIR="$CURRENT_DIR/app"
RUN_DIR="$SERVER_HOME/run"
LOG_DIR="$SERVER_HOME/logs"
PID_FILE="$RUN_DIR/server.pid"
LOG_FILE="$LOG_DIR/server.log"
BOOT_DISABLED="$RUN_DIR/boot.disabled"
PYTHON="${PYTHON:-python3}"

acquire_wake_lock() {
  if command -v termux-wake-lock >/dev/null 2>&1; then
    termux-wake-lock >/dev/null 2>&1 || true
  fi
}
release_wake_lock() {
  if command -v termux-wake-unlock >/dev/null 2>&1; then
    termux-wake-unlock >/dev/null 2>&1 || true
  fi
}

if [[ -L "$SERVER_HOME" || -L "$CURRENT_DIR" || -L "$APP_DIR" || -L "$RUN_DIR" || -L "$LOG_DIR" || -L "$PID_FILE" || -L "$LOG_FILE" || -L "$BOOT_DISABLED" || -L "$RUN_DIR/control.lock" ]]; then
  echo "Chemin ORION SERVER symbolique refusé." >&2
  exit 73
fi
if [[ ! -f "$APP_DIR/run_server.py" ]]; then
  echo "ORION SERVER non installé. Exécutez install_orion_server.sh." >&2
  exit 78
fi
mkdir -p "$RUN_DIR" "$LOG_DIR"
chmod 700 "$RUN_DIR" "$LOG_DIR"
if [[ ( -e "$PID_FILE" && ! -f "$PID_FILE" ) || ( -e "$LOG_FILE" && ! -f "$LOG_FILE" ) || ( -e "$BOOT_DISABLED" && ! -f "$BOOT_DISABLED" ) ]]; then
  echo "Fichier de contrôle ORION SERVER non régulier refusé." >&2
  exit 73
fi
if [[ -f "$BOOT_DISABLED" ]]; then rm -- "$BOOT_DISABLED"; fi
LOCK_DIR="$RUN_DIR/control.lock"
if ! mkdir "$LOCK_DIR" 2>/dev/null; then
  echo "Une opération ORION SERVER est déjà en cours." >&2
  exit 75
fi
trap 'rmdir "$LOCK_DIR" 2>/dev/null || true' EXIT

if [[ -e "$PID_FILE" ]]; then
  PID="$(cat "$PID_FILE" 2>/dev/null || true)"
  if [[ "$PID" =~ ^[0-9]+$ ]] && ! kill -0 "$PID" 2>/dev/null; then
    rm -- "$PID_FILE"
  elif [[ "$PID" =~ ^[0-9]+$ && -r "/proc/$PID/cmdline" ]]; then
    CMDLINE="$(tr '\0' ' ' < "/proc/$PID/cmdline" 2>/dev/null || true)"
    if [[ "$CMDLINE" == *"$APP_DIR/run_server.py"* ]]; then
      acquire_wake_lock
      echo "ORION SERVER est déjà démarré (PID $PID)."
      exit 0
    fi
    echo "PID réutilisé par un autre processus; aucun signal envoyé." >&2
    exit 75
  else
    echo "Fichier PID existant mais non vérifiable; conservé : $PID_FILE" >&2
    exit 75
  fi
fi

ORION_HOME_VALUE="${ORION_HOME:-$SERVER_HOME}"
ORION_DATA_VALUE="${ORION_DATA_DIR:-$SERVER_HOME/data}"
ORION_BRIDGE_VALUE="${ORION_BRIDGE_DATA_ROOT:-${ORION_DATA_ROOT:-$HOME/ORION_DATA}}"
PORT="${ORION_PORT:-8004}"
MODEL_MODE="${ORION_MODEL_MODE:-static}"
MODEL_ENV=(ORION_MODEL_MODE="$MODEL_MODE")
if [[ "$MODEL_MODE" == "adaptive" ]]; then
  MODEL_ENV+=(ORION_MODEL_URL="")
else
  MODEL_URL_VALUE="${ORION_MODEL_URL:-http://127.0.0.1:${ORION_QWEN_PORT:-8080}}"
  MODEL_ENV+=(ORION_MODEL_URL="$MODEL_URL_VALUE")
fi
QWEN_KEY_FILE="${ORION_QWEN_API_KEY_FILE:-$ORION_BRIDGE_VALUE/data/security/qwen-api-key}"
if [[ -e "$QWEN_KEY_FILE" || -L "$QWEN_KEY_FILE" ]]; then
  if [[ -L "$QWEN_KEY_FILE" || ! -f "$QWEN_KEY_FILE" ]]; then
    echo "Fichier de clé Qwen non sûr; serveur non démarré." >&2
    exit 73
  fi
  MODEL_ENV+=(ORION_QWEN_API_KEY_FILE="$QWEN_KEY_FILE")
fi

nohup env \
  ORION_HOME="$ORION_HOME_VALUE" \
  ORION_DATA_DIR="$ORION_DATA_VALUE" \
  ORION_BRIDGE_DATA_ROOT="$ORION_BRIDGE_VALUE" \
  ORION_PORT="$PORT" \
  "${MODEL_ENV[@]}" \
  PYTHONPATH="$APP_DIR" \
  "$PYTHON" "$APP_DIR/run_server.py" \
  >> "$LOG_FILE" 2>&1 < /dev/null &
PID=$!

TEMP_PID="$(mktemp "$RUN_DIR/.server.pid.XXXXXX")"
printf '%s\\n' "$PID" > "$TEMP_PID"
chmod 600 "$TEMP_PID"
mv -f -- "$TEMP_PID" "$PID_FILE"
acquire_wake_lock

if ORION_PORT="$PORT" "$PYTHON" - <<'PY'
import json
import os
import time
from urllib.request import HTTPRedirectHandler, build_opener

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

opener = build_opener(NoRedirect())
url = "http://127.0.0.1:" + os.environ["ORION_PORT"] + "/health"
for _ in range(40):
    try:
        with opener.open(url, timeout=0.5) as response:
            payload = json.loads(response.read(2048).decode("utf-8"))
            server_header = response.headers.get("Server", "").strip()
        if (response.status == 200 and payload.get("service") == "ORION SERVER"
            and server_header.startswith("ORION-Server/0.3.0")):
            raise SystemExit(0)
    except Exception:
        time.sleep(0.25)
raise SystemExit(1)
PY
then
  if ! kill -0 "$PID" 2>/dev/null || [[ ! -r "/proc/$PID/cmdline" ]]; then
    echo "Le processus lancé n'est plus vérifiable; inspectez $LOG_FILE." >&2
    exit 1
  fi
  CMDLINE="$(tr '\\0' ' ' < "/proc/$PID/cmdline" 2>/dev/null || true)"
  if [[ "$CMDLINE" != *"$APP_DIR/run_server.py"* ]]; then
    echo "Le PID lancé ne correspond pas au serveur attendu." >&2
    release_wake_lock
    exit 75
  fi
  echo "ORION SERVER prêt sur http://127.0.0.1:$PORT (PID $PID)."
  echo "Console web : http://127.0.0.1:$PORT"
  exit 0
fi

if ! kill -0 "$PID" 2>/dev/null; then release_wake_lock; fi
echo "ORION SERVER n'a pas confirmé son état de santé. Journaux : $LOG_FILE" >&2
exit 1
