#!/data/data/com.termux/files/usr/bin/bash
# Deploy the unified ORION Termux runtime without touching user data or models.
set -euo pipefail
umask 077

if [[ "${PREFIX:-}" != "/data/data/com.termux/files/usr" ]] || ! command -v pkg >/dev/null 2>&1; then
  echo "Ce déploiement doit être exécuté dans Termux Android." >&2
  exit 10
fi

SOURCE_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
ORION_HOME="$HOME/.orion"
RUNTIME_DEST="$ORION_HOME/termux-runtime"
BIN_DEST="$ORION_HOME/bin"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
STAGE="$ORION_HOME/.termux-runtime.stage.$$"
BACKUP="$ORION_HOME/termux-runtime.backup.$STAMP"

if [[ -L "$ORION_HOME" || -L "$RUNTIME_DEST" || -L "$BIN_DEST" ]]; then
  echo "Lien symbolique détecté dans le chemin d'installation ORION; déploiement refusé." >&2
  exit 11
fi
mkdir -p "$ORION_HOME" "$BIN_DEST"
chmod 700 "$ORION_HOME" "$BIN_DEST"

if [[ -e "$STAGE" || -e "$BACKUP" ]]; then
  echo "Chemin de staging ou de sauvegarde déjà existant; déploiement refusé." >&2
  exit 12
fi
mkdir -m 700 "$STAGE"
cleanup() { [[ ! -d "$STAGE" ]] || rm -rf -- "$STAGE"; }
trap cleanup EXIT

# Copy source only. Runtime data, private databases, caches and backups are excluded.
tar -C "$SOURCE_DIR" \
  --exclude='./$HOME' --exclude='./$HOME/**' \
  --exclude='*/__pycache__' --exclude='*.pyc' --exclude='*.bak*' \
  --exclude='./orion_infinix_acceptance.py' \
  -cf - . | tar -C "$STAGE" -xf -

python -c 'import sys; raise SystemExit(0 if sys.version_info >= (3, 10) else 1)' || {
  echo "Python 3.10 ou supérieur est requis." >&2
  exit 13
}
python -m compileall -q "$STAGE"
find "$STAGE" -type d -name __pycache__ -prune -exec rm -rf -- {} +
find "$STAGE" -type f -name '*.pyc' -delete
chmod -R u=rwX,go= "$STAGE"

for required in start_orion_termux.py orion_adaptive_qwen.py orion_termux_control.py orion_bridge_auth.py orion_memory_crypto.py orion_memory.py orion_memory_service.py orion_qwen_supervisor.py orion_termux_runtime.py orion_agents.py install_orion_widget.sh bin/orion bin/orion-android-start.sh bin/orion-android-stop.sh; do
  if [[ ! -f "$STAGE/$required" ]]; then
    echo "Fichier runtime requis absent : $required" >&2
    exit 14
  fi
done

# Preserve the previous code release; never remove it automatically.
if [[ -e "$RUNTIME_DEST" ]]; then
  if [[ ! -d "$RUNTIME_DEST" ]]; then
    echo "La destination runtime existe mais n'est pas un dossier." >&2
    exit 15
  fi
  mv -- "$RUNTIME_DEST" "$BACKUP"
fi
if ! mv -- "$STAGE" "$RUNTIME_DEST"; then
  if [[ -d "$BACKUP" && ! -e "$RUNTIME_DEST" ]]; then
    mv -- "$BACKUP" "$RUNTIME_DEST"
  fi
  echo "Installation atomique impossible; sauvegarde conservée." >&2
  exit 16
fi

install_wrapper() {
  local launcher="$1"
  local source="$RUNTIME_DEST/bin/$launcher"
  local target="$BIN_DEST/$launcher"
  local temp="$BIN_DEST/.orion-launcher.new.$$"
  if [[ -L "$target" || ( -e "$target" && ! -f "$target" ) ]]; then
    echo "Refus de remplacer une cible non régulière : $target" >&2
    return 1
  fi
  install -m 700 "$source" "$temp"
  if [[ -f "$target" ]]; then
    mv -- "$target" "$target.backup.$STAMP"
  fi
  if ! mv -- "$temp" "$target"; then
    if [[ -f "$target.backup.$STAMP" ]]; then
      mv -- "$target.backup.$STAMP" "$target"
    fi
    return 1
  fi
}
install_wrapper orion
install_wrapper orion-android-start.sh
install_wrapper orion-android-stop.sh

# Install Termux:Widget shortcuts when their directory is safe. Existing unmanaged
# shortcuts are preserved; this optional step never rolls back the runtime deployment.
if ! bash "$RUNTIME_DEST/install_orion_widget.sh"; then
  echo "AVERTISSEMENT : runtime déployé, mais les raccourcis Termux:Widget n'ont pas été modifiés." >&2
fi

trap - EXIT
echo "Runtime ORION déployé : $RUNTIME_DEST"
echo "Lanceurs Android/Termux installés : $BIN_DEST"
if [[ -d "$BACKUP" ]]; then
  echo "Ancienne version conservée : $BACKUP"
fi
echo "Aucune mémoire, base de données, configuration .orion-env ou GGUF n'a été déplacé ou supprimé."
echo "Le test final sur l'appareil reste une étape distincte et n'a pas été lancé."
