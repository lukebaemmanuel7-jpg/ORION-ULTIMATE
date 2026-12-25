#!/usr/bin/env bash
set -euo pipefail

SOURCE_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
WORKSPACE="$SOURCE_ROOT/workspace"
SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
CURRENT_DIR="$SERVER_HOME/current"
BACKUP_ROOT="$SERVER_HOME/backups"

if [[ -z "${HOME:-}" || "$SERVER_HOME" == "/" || "$SERVER_HOME" == "$HOME" ]]; then
  echo "ORION_SERVER_HOME invalide." >&2
  exit 64
fi
if [[ -L "$SERVER_HOME" || -L "$CURRENT_DIR" || -L "$BACKUP_ROOT" ]]; then
  echo "Répertoire ORION SERVER symbolique refusé." >&2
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
for path in "$SERVER_HOME/run" "$SERVER_HOME/logs" "$SERVER_HOME/data" "$SERVER_HOME/models" "$SERVER_HOME/cache"; do
  if [[ -L "$path" ]]; then
    echo "Chemin ORION SERVER symbolique refusé : $path" >&2
    exit 73
  fi
done
mkdir -p "$BACKUP_ROOT" "$SERVER_HOME/run" "$SERVER_HOME/logs" "$SERVER_HOME/data" "$SERVER_HOME/models" "$SERVER_HOME/cache"
chmod 700 "$SERVER_HOME/run" "$SERVER_HOME/logs" "$SERVER_HOME/data"

STAGE="$(mktemp -d "$SERVER_HOME/.install-stage.XXXXXX")"
BACKUP="$BACKUP_ROOT/release-$(date +%Y%m%d-%H%M%S)-$$"
PUBLISHED=0
cleanup() {
  if [[ "$PUBLISHED" != "1" && -d "$BACKUP/current" && ! -e "$CURRENT_DIR" ]]; then
    mv "$BACKUP/current" "$CURRENT_DIR"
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
