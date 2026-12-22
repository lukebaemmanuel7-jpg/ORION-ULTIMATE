#!/usr/bin/env bash
# ORION-ULTIMATE — Bibliothèque commune Termux / Termux:Widget
# Zéro dépendance externe. Compatible Linux & Android Termux.

ORION_VERSION="0.4.0-termux-widget"
ORION_IDENTITY="ORION — Omniscient Responsive Information & Operations Network"
ORION_MOTTO="Comprendre. Anticiper. Analyser. Agir."

# Répertoire racine de la distribution termux-widget
if [ -z "${ORION_WIDGET_ROOT:-}" ]; then
  _orion_lib_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
  ORION_WIDGET_ROOT="$(cd "$_orion_lib_dir/.." && pwd)"
fi

# Répertoires utilisateur et runtime
ORION_HOME="${ORION_HOME:-$HOME/.orion}"
ORION_STATE_DIR="$ORION_HOME/state"
ORION_LOG_DIR="$ORION_HOME/logs"
ORION_BACKUP_DIR="$ORION_HOME/backups"
ORION_MODELS_DIR="${ORION_MODELS_DIR:-$ORION_HOME/models}"

# Par défaut, dist/ est recherché dans le dépôt parent ou dans $ORION_HOME/web
if [ -z "${ORION_WEB_DIR:-}" ]; then
  if [ -f "$ORION_WIDGET_ROOT/../dist/index.html" ]; then
    ORION_WEB_DIR="$(cd "$ORION_WIDGET_ROOT/../dist" && pwd)"
  elif [ -f "$ORION_HOME/web/index.html" ]; then
    ORION_WEB_DIR="$ORION_HOME/web"
  else
    ORION_WEB_DIR="$ORION_HOME/web"
  fi
fi

# Paramètres réseau strictement loopback par défaut
ORION_HOST="${ORION_HOST:-127.0.0.1}"
ORION_PORT="${ORION_PORT:-8080}"
ORION_LLM_HOST="${ORION_LLM_HOST:-127.0.0.1}"
ORION_LLM_PORT="${ORION_LLM_PORT:-8081}"
ORION_QWEN_ADAPTIVE="${ORION_QWEN_ADAPTIVE:-0}"
ORION_QWEN_GATEWAY_PORT="${ORION_QWEN_GATEWAY_PORT:-8081}"
ORION_QWEN_UPSTREAM_PORT="${ORION_QWEN_UPSTREAM_PORT:-8082}"

# Seuils matériels conservateurs (Infinix / Android milieu de gamme)
ORION_MIN_RAM_MB="${ORION_MIN_RAM_MB:-1200}"
ORION_LLM_MIN_RAM_MB="${ORION_LLM_MIN_RAM_MB:-2200}"
ORION_MIN_DISK_MB="${ORION_MIN_DISK_MB:-200}"
ORION_MAX_LOG_BYTES="${ORION_MAX_LOG_BYTES:-2097152}"

# Fichiers d'état
ORION_TOKEN_FILE="$ORION_STATE_DIR/bridge.token"
ORION_RUNTIME_ID_FILE="$ORION_STATE_DIR/runtime.id"
ORION_BRIDGE_PID_FILE="$ORION_STATE_DIR/bridge.pid"
ORION_LLM_PID_FILE="$ORION_STATE_DIR/llm.pid"
ORION_QWEN_GATEWAY_PID_FILE="$ORION_STATE_DIR/qwen-gateway.pid"
ORION_QWEN_TOKEN_FILE="$ORION_STATE_DIR/qwen-gateway.token"
ORION_QWEN_CONFIG_FILE="$ORION_HOME/qwen-models.json"
ORION_BRIDGE_LOG="$ORION_LOG_DIR/bridge.log"
ORION_LLM_LOG="$ORION_LOG_DIR/llm.log"
ORION_EVENTS_LOG="$ORION_LOG_DIR/events.log"

orion_ensure_dirs() {
  mkdir -p "$ORION_HOME" "$ORION_STATE_DIR" "$ORION_LOG_DIR" "$ORION_BACKUP_DIR" "$ORION_MODELS_DIR"
  chmod 700 "$ORION_HOME" "$ORION_STATE_DIR" "$ORION_LOG_DIR" "$ORION_BACKUP_DIR" 2>/dev/null || true
}

orion_rotate_log() {
  local log_file="$1"
  if [ -f "$log_file" ]; then
    local size=0
    size="$(wc -c < "$log_file" 2>/dev/null | tr -d ' ')"
    if [ -n "$size" ] && [ "$size" -gt "$ORION_MAX_LOG_BYTES" ] 2>/dev/null; then
      mv -f "$log_file" "${log_file}.1"
      : > "$log_file"
      chmod 600 "$log_file" "${log_file}.1" 2>/dev/null || true
    fi
  fi
}

orion_log() {
  local level="$1"
  shift
  local msg="$*"
  local ts
  ts="$(date -u +"%Y-%m-%dT%H:%M:%SZ" 2>/dev/null || date)"
  orion_ensure_dirs
  orion_rotate_log "$ORION_EVENTS_LOG"
  printf '%s [%s] %s\n' "$ts" "$level" "$msg" >> "$ORION_EVENTS_LOG"
  chmod 600 "$ORION_EVENTS_LOG" 2>/dev/null || true
  printf '[ORION:%s] %s\n' "$level" "$msg"
}

orion_toast() {
  local message="$1"
  if command -v termux-toast >/dev/null 2>&1; then
    termux-toast -s "$message" >/dev/null 2>&1 || true
  fi
}

orion_notify() {
  local title="$1"
  local content="$2"
  if command -v termux-notification >/dev/null 2>&1; then
    termux-notification --id orion-runtime --title "$title" --content "$content" >/dev/null 2>&1 || true
  fi
}

orion_ensure_token() {
  orion_ensure_dirs
  local valid="no"
  if [ -f "$ORION_TOKEN_FILE" ]; then
    local existing
    existing="$(tr -d '[:space:]' < "$ORION_TOKEN_FILE")"
    if python3 -c "import sys,re,base64; t=sys.argv[1]; ok=bool(re.fullmatch(r'[A-Za-z0-9_-]{43}', t)) and len(base64.urlsafe_b64decode(t+'='))==32; raise SystemExit(0 if ok else 1)" "$existing" 2>/dev/null; then
      valid="yes"
    fi
  fi

  if [ "$valid" != "yes" ]; then
    local new_token
    new_token="$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')"
    umask 077
    printf '%s\n' "$new_token" > "$ORION_TOKEN_FILE"
    chmod 600 "$ORION_TOKEN_FILE"
    orion_log "INFO" "Nouveau jeton d'appairage généré (mode 0600, empreinte masquée)."
  else
    chmod 600 "$ORION_TOKEN_FILE" 2>/dev/null || true
  fi
}

orion_ensure_runtime_id() {
  orion_ensure_dirs
  if [ ! -s "$ORION_RUNTIME_ID_FILE" ]; then
    umask 077
    python3 -c 'import secrets; print("termux-" + secrets.token_hex(6))' > "$ORION_RUNTIME_ID_FILE"
    chmod 600 "$ORION_RUNTIME_ID_FILE"
  fi
}

orion_pid_alive() {
  local pid_file="$1"
  if [ ! -f "$pid_file" ]; then
    return 1
  fi
  local pid
  pid="$(tr -d '[:space:]' < "$pid_file")"
  case "$pid" in
    ''|*[!0-9]*) return 1 ;;
  esac
  kill -0 "$pid" 2>/dev/null
}

orion_read_pid() {
  local pid_file="$1"
  if [ -f "$pid_file" ]; then
    tr -d '[:space:]' < "$pid_file"
  fi
}

orion_cleanup_stale_pid() {
  local pid_file="$1"
  if [ -f "$pid_file" ] && ! orion_pid_alive "$pid_file"; then
    rm -f "$pid_file"
    return 0
  fi
  return 1
}

orion_stop_pidfile() {
  local pid_file="$1"
  local label="$2"
  if ! [ -f "$pid_file" ]; then
    return 0
  fi
  local pid
  pid="$(orion_read_pid "$pid_file")"
  if ! orion_pid_alive "$pid_file"; then
    rm -f "$pid_file"
    orion_log "INFO" "$label : fichier PID obsolète supprimé."
    return 0
  fi

  kill -TERM "$pid" 2>/dev/null || true
  local i=0
  while [ "$i" -lt 20 ]; do
    if ! kill -0 "$pid" 2>/dev/null; then
      rm -f "$pid_file"
      orion_log "INFO" "$label arrêté proprement (PID $pid)."
      return 0
    fi
    sleep 0.2
    i=$((i + 1))
  done

  kill -KILL "$pid" 2>/dev/null || true
  rm -f "$pid_file"
  orion_log "WARN" "$label forcé à s'arrêter (SIGKILL, PID $pid)."
  return 0
}

orion_get_available_ram_mb() {
  if [ -r /proc/meminfo ]; then
    awk '
      /^MemAvailable:/ { print int($2 / 1024); found=1; exit }
      /^MemFree:/ { free=$2 }
      /^Cached:/ { cached=$2 }
      END { if (!found) { if (free+cached > 0) print int((free+cached)/1024); else print -1 } }
    ' /proc/meminfo
  else
    echo -1
  fi
}

orion_get_available_disk_mb() {
  local target="$ORION_HOME"
  [ -d "$target" ] || target="$HOME"
  df -Pk "$target" 2>/dev/null | awk 'NR==2 { print int($4 / 1024) }'
}

orion_find_gguf_model() {
  if [ -n "${ORION_LLM_MODEL:-}" ] && [ -f "$ORION_LLM_MODEL" ]; then
    printf '%s\n' "$ORION_LLM_MODEL"
    return 0
  fi
  local candidate=""
  for candidate in "$ORION_MODELS_DIR"/*.gguf; do
    if [ -f "$candidate" ]; then
      printf '%s\n' "$candidate"
      return 0
    fi
  done
  return 1
}

orion_health_check() {
  local token=""
  [ -f "$ORION_TOKEN_FILE" ] && token="$(tr -d '[:space:]' < "$ORION_TOKEN_FILE")"
  python3 - "$ORION_HOST" "$ORION_PORT" "$token" <<'PY'
import json, sys, urllib.request, urllib.error

host, port, token = sys.argv[1], sys.argv[2], sys.argv[3]
url = f"http://{host}:{port}/health"
req = urllib.request.Request(url, method="GET")
if token:
    req.add_header("Authorization", f"Bearer {token}")
try:
    with urllib.request.urlopen(req, timeout=2.0) as resp:
        body = resp.read().decode("utf-8", errors="replace")
        print(body)
        raise SystemExit(0 if resp.status == 200 else 1)
except Exception:
    raise SystemExit(1)
PY
}

orion_is_loopback_host() {
  case "$1" in
    127.0.0.1|localhost|::1|"[::1]") return 0 ;;
    *) return 1 ;;
  esac
}
