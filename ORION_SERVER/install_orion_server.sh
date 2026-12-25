#!/usr/bin/env bash
set -euo pipefail

SOURCE_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
WORKSPACE="$SOURCE_ROOT/workspace"
SOURCE_MIRROR="$SOURCE_ROOT/source"
SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
CURRENT_DIR="$SERVER_HOME/current"
BACKUP_ROOT="$SERVER_HOME/backups"
RUN_DIR="$SERVER_HOME/run"
CONTROL_LOCK="$RUN_DIR/control.lock"

if [[ -z "${HOME:-}" || "$SERVER_HOME" == "/" || "$SERVER_HOME" == "$HOME" ]]; then
  echo "ORION_SERVER_HOME invalide." >&2
  exit 64
fi
if [[ -L "$SERVER_HOME" || -L "$CURRENT_DIR" || -L "$BACKUP_ROOT" || -L "$RUN_DIR" ]]; then
  echo "Répertoire ORION SERVER symbolique refusé." >&2
  exit 73
fi
if [[ ! -f "$WORKSPACE/run_server.py" || ! -f "$SOURCE_MIRROR/termux-runtime/orion_bridge_auth.py" ]]; then
  echo "Workspace ORION SERVER incomplet." >&2
  exit 66
fi
if ! python3 - <<'PY'
import sys
raise SystemExit(0 if sys.version_info >= (3, 10) else 1)
PY
then
  echo "Python 3.10 ou supérieur est requis." >&2
  exit 69
fi
if find "$WORKSPACE" "$SOURCE_MIRROR" "$SOURCE_ROOT/bin" -type l -print -quit 2>/dev/null | grep -q .; then
  echo "Source contenant un lien symbolique refusée." >&2
  exit 73
fi

mkdir -p "$SERVER_HOME"
chmod 700 "$SERVER_HOME"
mkdir -p "$RUN_DIR"
if ! mkdir "$CONTROL_LOCK" 2>/dev/null; then
  echo "Une opération ORION SERVER est déjà en cours." >&2
  exit 75
fi

STAGE=""
BACKUP="$BACKUP_ROOT/release-$(date +%Y%m%d-%H%M%S)-$$"
PUBLISHED=0
cleanup() {
  if [[ "$PUBLISHED" != "1" && -d "$BACKUP/current" && ! -e "$CURRENT_DIR" ]]; then
    mv "$BACKUP/current" "$CURRENT_DIR"
  fi
  if [[ -n "$STAGE" && -d "$STAGE" ]]; then rm -rf -- "$STAGE"; fi
  rmdir "$CONTROL_LOCK" 2>/dev/null || true
}
trap cleanup EXIT

for path in "$SERVER_HOME/logs" "$SERVER_HOME/data" "$SERVER_HOME/models" "$SERVER_HOME/cache" "$BACKUP_ROOT"; do
  if [[ -L "$path" ]]; then
    echo "Chemin ORION SERVER symbolique refusé : $path" >&2
    exit 73
  fi
done
mkdir -p "$SERVER_HOME/logs" "$SERVER_HOME/data" "$SERVER_HOME/models" "$SERVER_HOME/cache" "$BACKUP_ROOT"
chmod 700 "$RUN_DIR" "$SERVER_HOME/logs" "$SERVER_HOME/data"

PID_FILE="$RUN_DIR/server.pid"
if [[ -L "$PID_FILE" ]]; then
  echo "Fichier PID symbolique refusé." >&2
  exit 73
fi
if [[ -e "$PID_FILE" ]]; then
  PID="$(cat "$PID_FILE" 2>/dev/null || true)"
  if [[ "$PID" =~ ^[0-9]+$ ]] && kill -0 "$PID" 2>/dev/null; then
    echo "ORION SERVER semble actif (PID $PID); arrêtez-le avant la mise à jour." >&2
    exit 75
  elif [[ "$PID" =~ ^[0-9]+$ ]]; then
    rm -- "$PID_FILE"
  else
    echo "Fichier PID non valide; installation refusée." >&2
    exit 75
  fi
fi
for cmdfile in /proc/[0-9]*/cmdline; do
  [[ -r "$cmdfile" ]] || continue
  CMDLINE="$(tr '\0' ' ' < "$cmdfile" 2>/dev/null || true)"
  if [[ "$CMDLINE" == *"$CURRENT_DIR/app/run_server.py"* ]]; then
    echo "Un serveur utilise encore le répertoire courant; arrêt requis avant installation." >&2
    exit 75
  fi
done

STAGE="$(mktemp -d "$SERVER_HOME/.install-stage.XXXXXX")"
mkdir -p "$STAGE/app" "$STAGE/bin" "$STAGE/source"
cp -R "$WORKSPACE/." "$STAGE/app/"
cp -R "$SOURCE_ROOT/bin/." "$STAGE/bin/"
cp -R "$SOURCE_MIRROR/." "$STAGE/source/"
test -f "$STAGE/app/run_server.py"
test -f "$STAGE/source/termux-runtime/orion_bridge_auth.py"
test -f "$STAGE/source/termux-runtime/orion_calculator.py"
test -f "$STAGE/bin/start.sh"
test -f "$STAGE/bin/stop.sh"
test -f "$STAGE/bin/install_termux_boot.sh"
chmod 700 "$STAGE/bin/"*.sh

if [[ -e "$CURRENT_DIR" ]]; then
  if [[ -L "$CURRENT_DIR" || ! -d "$CURRENT_DIR" ]]; then
    echo "Destination current non sûre." >&2
    exit 73
  fi
  mkdir -p "$BACKUP"
  mv "$CURRENT_DIR" "$BACKUP/current"
fi
if ! mv "$STAGE" "$CURRENT_DIR"; then
  echo "Publication du serveur échouée; sauvegarde conservée." >&2
  exit 74
fi
STAGE=""
PUBLISHED=1

echo "ORION SERVER installé dans : $CURRENT_DIR"
echo "Données, modèles, journaux et configuration existants préservés."
echo "Démarrage : $CURRENT_DIR/bin/start.sh"
echo "Arrêt : $CURRENT_DIR/bin/stop.sh"
