#!/data/data/com.termux/files/usr/bin/bash
# Deploy the unified ORION Termux runtime without touching user data or models.
set -euo pipefail
umask 077
if [[ "${PREFIX:-}" != "/data/data/com.termux/files/usr" ]] || ! command -v pkg >/dev/null 2>&1; then
  echo "Ce déploiement doit être exécuté dans Termux Android." >&2; exit 10
fi
SOURCE_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
ORION_HOME="$HOME/.orion"
RUNTIME_DEST="$ORION_HOME/termux-runtime"
BIN_DEST="$ORION_HOME/bin"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
STAGE="$ORION_HOME/.termux-runtime.stage.$$"
BACKUP="$ORION_HOME/termux-runtime.backup.$STAMP"
WRAPPERS=(orion orion-android-start.sh orion-android-stop.sh)
WRAPPER_TEMPS=()
WRAPPER_BACKUPS=()
WRAPPER_INSTALLED=()
if [[ -L "$ORION_HOME" || -L "$RUNTIME_DEST" || -L "$BIN_DEST" ]]; then
  echo "Lien symbolique détecté dans le chemin d'installation ORION; déploiement refusé." >&2; exit 11
fi
mkdir -p "$ORION_HOME" "$BIN_DEST"
chmod 700 "$ORION_HOME" "$BIN_DEST"
if [[ -e "$STAGE" || -e "$BACKUP" ]]; then
  echo "Chemin de staging ou de sauvegarde déjà existant; déploiement refusé." >&2; exit 12
fi
mkdir -m 700 "$STAGE"
cleanup() {
  local tmp
  for tmp in "${WRAPPER_TEMPS[@]}"; do [[ ! -e "$tmp" ]] || rm -f -- "$tmp"; done
  [[ ! -d "$STAGE" ]] || rm -rf -- "$STAGE"
}
trap cleanup EXIT
tar -C "$SOURCE_DIR" --exclude='./$HOME' --exclude='./$HOME/**' --exclude='*/__pycache__' --exclude='*.pyc' --exclude='*.bak*' --exclude='./orion_infinix_acceptance.py' -cf - . | tar -C "$STAGE" -xf -
python -c 'import sys; raise SystemExit(0 if sys.version_info >= (3, 10) else 1)' || { echo "Python 3.10 ou supérieur est requis." >&2; exit 13; }
python -m compileall -q "$STAGE"
find "$STAGE" -type d -name __pycache__ -prune -exec rm -rf -- {} +
find "$STAGE" -type f -name '*.pyc' -delete
chmod -R u=rwX,go= "$STAGE"
for required in start_orion_termux.py orion_adaptive_qwen.py orion_termux_control.py orion_bridge_auth.py orion_memory_crypto.py orion_memory.py orion_memory_service.py orion_qwen_supervisor.py orion_termux_runtime.py install_orion_widget.sh bin/orion bin/orion-android-start.sh bin/orion-android-stop.sh; do
  [[ -f "$STAGE/$required" ]] || { echo "Fichier runtime requis absent : $required" >&2; exit 14; }
done

# Preflight all launcher destinations and stage replacements before touching runtime.
for i in "${!WRAPPERS[@]}"; do
  launcher="${WRAPPERS[$i]}"
  source="$STAGE/bin/$launcher"
  target="$BIN_DEST/$launcher"
  backup="$target.backup.$STAMP"
  temp="$BIN_DEST/.orion-launcher.new.$$.$i"
  [[ -f "$source" ]] || { echo "Lanceur source absent : $source" >&2; exit 17; }
  [[ ! -L "$target" && ( ! -e "$target" || -f "$target" ) ]] || { echo "Refus de remplacer une cible non régulière : $target" >&2; exit 18; }
  [[ ! -e "$backup" && ! -e "$temp" ]] || { echo "Sauvegarde ou fichier temporaire déjà présent : $target" >&2; exit 19; }
  install -m 700 "$source" "$temp"
  WRAPPER_TEMPS+=("$temp")
  WRAPPER_BACKUPS+=("$backup")
done

if [[ -e "$RUNTIME_DEST" ]]; then
  [[ -d "$RUNTIME_DEST" ]] || { echo "La destination runtime existe mais n'est pas un dossier." >&2; exit 15; }
  mv -- "$RUNTIME_DEST" "$BACKUP"
fi
if ! mv -- "$STAGE" "$RUNTIME_DEST"; then
  [[ ! -d "$BACKUP" || -e "$RUNTIME_DEST" ]] || mv -- "$BACKUP" "$RUNTIME_DEST"
  echo "Installation atomique impossible; sauvegarde conservée." >&2; exit 16
fi

rollback_deployment() {
  local i launcher target backup
  for ((i=${#WRAPPERS[@]}-1; i>=0; i--)); do
    launcher="${WRAPPERS[$i]}"; target="$BIN_DEST/$launcher"; backup="${WRAPPER_BACKUPS[$i]}"
    if [[ -f "$backup" ]]; then
      rm -f -- "$target"
      mv -- "$backup" "$target" || echo "ERREUR : restauration manuelle requise pour $target" >&2
    elif [[ " ${WRAPPER_INSTALLED[*]} " == *" $launcher "* ]]; then
      rm -f -- "$target"
    fi
  done
  if [[ -d "$RUNTIME_DEST" ]]; then mv -- "$RUNTIME_DEST" "$STAGE" || true; fi
  if [[ -d "$BACKUP" && ! -e "$RUNTIME_DEST" ]]; then mv -- "$BACKUP" "$RUNTIME_DEST" || true; fi
}
for i in "${!WRAPPERS[@]}"; do
  launcher="${WRAPPERS[$i]}"; target="$BIN_DEST/$launcher"
  backup="${WRAPPER_BACKUPS[$i]}"; temp="${WRAPPER_TEMPS[$i]}"
  if [[ -f "$target" ]] && ! mv -- "$target" "$backup"; then
    rollback_deployment; echo "Impossible de sauvegarder le lanceur existant : $target" >&2; exit 20
  fi
  if ! mv -- "$temp" "$target"; then
    [[ ! -f "$backup" ]] || mv -- "$backup" "$target" || true
    rollback_deployment; echo "Impossible d'installer le lanceur : $target" >&2; exit 21
  fi
  WRAPPER_INSTALLED+=("$launcher")
done
if ! bash "$RUNTIME_DEST/install_orion_widget.sh"; then
  echo "AVERTISSEMENT : runtime déployé, mais les raccourcis Termux:Widget n'ont pas été modifiés." >&2
fi
trap - EXIT
echo "Runtime ORION déployé : $RUNTIME_DEST"
echo "Lanceurs Android/Termux installés : $BIN_DEST"
[[ ! -d "$BACKUP" ]] || echo "Ancienne version conservée : $BACKUP"
echo "Aucune mémoire, base de données, configuration .orion-env ou GGUF n'a été déplacé ou supprimé."
echo "Le test final sur l'appareil reste une étape distincte et n'a pas été lancé."
