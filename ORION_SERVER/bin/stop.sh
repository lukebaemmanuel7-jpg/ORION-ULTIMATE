#!/usr/bin/env bash
set -euo pipefail

SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
CURRENT_DIR="$SERVER_HOME/current"
APP_DIR="$CURRENT_DIR/app"
PID_FILE="$SERVER_HOME/run/server.pid"

if [[ -L "$SERVER_HOME" || -L "$CURRENT_DIR" || -L "$APP_DIR" || -L "$PID_FILE" ]]; then
  echo "Chemin ORION SERVER symbolique refusé." >&2
  exit 73
fi
RUN_DIR="$SERVER_HOME/run"
LOCK_DIR="$RUN_DIR/control.lock"
if ! mkdir "$LOCK_DIR" 2>/dev/null; then
  echo "Une opération ORION SERVER est déjà en cours." >&2
  exit 75
fi
trap 'rmdir "$LOCK_DIR" 2>/dev/null || true' EXIT
if [[ ! -f "$PID_FILE" ]]; then
  if command -v termux-wake-unlock >/dev/null 2>&1; then termux-wake-unlock >/dev/null 2>&1 || true; fi
  echo "Aucun PID ORION SERVER enregistré."
  exit 0
fi
PID="$(cat "$PID_FILE" 2>/dev/null || true)"
if [[ ! "$PID" =~ ^[0-9]+$ ]]; then
  echo "Fichier PID invalide; conservé pour inspection." >&2
  exit 75
fi
if ! kill -0 "$PID" 2>/dev/null; then
  rm -- "$PID_FILE"
  if command -v termux-wake-unlock >/dev/null 2>&1; then termux-wake-unlock >/dev/null 2>&1 || true; fi
  echo "Ancien fichier PID nettoyé; aucun processus actif."
  exit 0
fi
if [[ ! -r "/proc/$PID/cmdline" ]]; then
  echo "Processus non vérifiable; fichier PID conservé." >&2
  exit 75
fi
CMDLINE="$(tr '\0' ' ' < "/proc/$PID/cmdline" 2>/dev/null || true)"
if [[ "$CMDLINE" != *"$APP_DIR/run_server.py"* ]]; then
  echo "Le PID ne correspond pas au lanceur ORION SERVER; aucun signal envoyé." >&2
  exit 75
fi

kill -TERM "$PID"
for _ in $(seq 1 40); do
  if [[ ! -r "/proc/$PID/cmdline" ]]; then
    CURRENT="$(cat "$PID_FILE" 2>/dev/null || true)"
    if [[ "$CURRENT" == "$PID" && ! -L "$PID_FILE" ]]; then
      rm -- "$PID_FILE"
    fi
    if command -v termux-wake-unlock >/dev/null 2>&1; then termux-wake-unlock >/dev/null 2>&1 || true; fi
    echo "ORION SERVER arrêté proprement."
    exit 0
  fi
  sleep 0.25
done

echo "Délai d'arrêt dépassé; aucun SIGKILL automatique n'a été envoyé." >&2
exit 75
