#!/usr/bin/env bash
set -euo pipefail

SOURCE_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
WORKSPACE="$SOURCE_ROOT/workspace"
SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
APP_DIR="$SERVER_HOME/app"
BIN_DIR="$SERVER_HOME/bin"
BACKUP_ROOT="$SERVER_HOME/backups"

if [[ -z "${HOME:-}" || "$SERVER_HOME" == "/" || "$SERVER_HOME" == "$HOME" ]]; then
  echo "ORION_SERVER_HOME invalide." >&2
  exit 64
fi
if [[ -L "$SERVER_HOME" ]]; then
  echo "Répertoire serveur symbolique refusé." >&2
  exit 73
fi
if [[ ! -f "$WORKSPACE/run_server.py" ]]; then
  echo "Workspace ORION SERVER incomplet." >&2
  exit 66
fi
if find "$WORKSPACE" "$SOURCE_ROOT/bin" -type l -print -quit 2>/dev/null | grep -q .; then
  echo "Source contenant un lien symbolique refusée." >&2
  exit 73
fi

mkdir -p "$SERVER_HOME"
chmod 700 "$SERVER_HOME"
for path in "$APP_DIR" "$BIN_DIR" "$BACKUP_ROOT" "$SERVER_HOME/run" "$SERVER_HOME/logs" "$SERVER_HOME/data" "$SERVER_HOME/models" "$SERVER_HOME/cache"; do
  if [[ -L "$path" ]]; then
    echo "Chemin ORION SERVER symbolique refusé : $path" >&2
    exit 73
  fi
done
mkdir -p "$BACKUP_ROOT" "$SERVER_HOME/run" "$SERVER_HOME/logs" "$SERVER_HOME/data" "$SERVER_HOME/models" "$SERVER_HOME/cache"
chmod 700 "$SERVER_HOME/run" "$SERVER_HOME/logs" "$SERVER_HOME/data"

STAGE="$(mktemp -d "$SERVER_HOME/.install-stage.XXXXXX")"
BACKUP="$BACKUP_ROOT/install-$(date +%Y%m%d-%H%M%S)-$$"
restore() {
  if [[ -d "$BACKUP/app" && ! -e "$APP_DIR" ]]; then mv "$BACKUP/app" "$APP_DIR"; fi
  if [[ -d "$BACKUP/bin" && ! -e "$BIN_DIR" ]]; then mv "$BACKUP/bin" "$BIN_DIR"; fi
}
cleanup() {
  if [[ -d "$BACKUP" ]]; then
    if [[ ! -e "$APP_DIR" && -d "$BACKUP/app" ]]; then mv "$BACKUP/app" "$APP_DIR"; fi
    if [[ ! -e "$BIN_DIR" && -d "$BACKUP/bin" ]]; then mv "$BACKUP/bin" "$BIN_DIR"; fi
  fi
  if [[ -n "${STAGE:-}" && -d "$STAGE" ]]; then rm -rf -- "$STAGE"; fi
}
trap cleanup EXIT

mkdir -p "$STAGE/app" "$STAGE/bin"
cp -R "$WORKSPACE/." "$STAGE/app/"
cp -R "$SOURCE_ROOT/bin/." "$STAGE/bin/"
test -f "$STAGE/app/run_server.py"
test -f "$STAGE/bin/start.sh"
test -f "$STAGE/bin/stop.sh"
chmod 700 "$STAGE/bin/"*.sh

if [[ -e "$APP_DIR" ]]; then
  if [[ -L "$APP_DIR" || ! -d "$APP_DIR" ]]; then
    echo "Destination app non sûre." >&2
    exit 73
  fi
  mkdir -p "$BACKUP"
  mv "$APP_DIR" "$BACKUP/app"
fi
if [[ -e "$BIN_DIR" ]]; then
  if [[ -L "$BIN_DIR" || ! -d "$BIN_DIR" ]]; then
    restore
    echo "Destination bin non sûre." >&2
    exit 73
  fi
  mkdir -p "$BACKUP"
  mv "$BIN_DIR" "$BACKUP/bin"
fi

if ! mv "$STAGE/app" "$APP_DIR"; then
  restore
  echo "Publication du workspace échouée; sauvegarde conservée." >&2
  exit 74
fi
if ! mv "$STAGE/bin" "$BIN_DIR"; then
  mv "$APP_DIR" "$STAGE/app"
  restore
  echo "Publication des lanceurs échouée; sauvegarde conservée." >&2
  exit 74
fi

echo "ORION SERVER installé dans : $SERVER_HOME"
echo "Données et modèles existants préservés."
echo "Démarrage : $BIN_DIR/start.sh"
echo "Arrêt : $BIN_DIR/stop.sh"
