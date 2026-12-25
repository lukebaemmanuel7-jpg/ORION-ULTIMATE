#!/usr/bin/env bash
set -euo pipefail

SERVER_HOME="${ORION_SERVER_HOME:-$HOME/.orion-server}"
CURRENT_DIR="$SERVER_HOME/current"
BIN_DIR="$CURRENT_DIR/bin"
START_SCRIPT="$BIN_DIR/start.sh"
TERMUX_CONFIG_DIR="$HOME/.termux"
BOOT_DIR="$TERMUX_CONFIG_DIR/boot"
TARGET="$BOOT_DIR/ORION-server"
MARKER="# ORION-TERMUX-BOOT v1"

if [[ -z "${PREFIX:-}" || "$PREFIX" != */com.termux/files/usr ]]; then
  echo "Ce programme doit être exécuté depuis Termux." >&2
  exit 64
fi
if [[ "$SERVER_HOME" == "/" || -L "$SERVER_HOME" || -L "$CURRENT_DIR" || -L "$BIN_DIR" || -L "$START_SCRIPT" || -L "$TERMUX_CONFIG_DIR" || -L "$BOOT_DIR" || -L "$TARGET" ]]; then
  echo "Chemin Termux Boot symbolique ou invalide refusé." >&2
  exit 73
fi
if [[ ! -f "$START_SCRIPT" || ! -x "$START_SCRIPT" ]]; then
  echo "ORION SERVER n'est pas installé dans : $SERVER_HOME" >&2
  exit 78
fi
if [[ -e "$TERMUX_CONFIG_DIR" && ! -d "$TERMUX_CONFIG_DIR" ]]; then
  echo "Répertoire de configuration Termux non valide." >&2
  exit 73
fi
mkdir -p "$BOOT_DIR"
chmod 700 "$BOOT_DIR"
if [[ -e "$TARGET" ]]; then
  if [[ ! -f "$TARGET" ]]; then
    echo "Cible de démarrage non régulière refusée : $TARGET" >&2
    exit 73
  fi
  if ! grep -Fqx "$MARKER" "$TARGET" 2>/dev/null; then
    echo "Un script non géré existe déjà : $TARGET" >&2
    exit 75
  fi
fi

TEMP="$(mktemp "$BOOT_DIR/.ORION-server.XXXXXX")"
cleanup() { rm -f -- "$TEMP"; }
trap cleanup EXIT
{
  printf '%s\n' '#!/data/data/com.termux/files/usr/bin/bash'
  printf '%s\n' "$MARKER"
  printf '%s\n' 'set -euo pipefail'
  printf 'SERVER_HOME=%q\n' "$SERVER_HOME"
  cat <<'BOOT'
START_SCRIPT="$SERVER_HOME/current/bin/start.sh"
if [[ -x "$START_SCRIPT" ]]; then
  "$START_SCRIPT" >> "$SERVER_HOME/logs/boot.log" 2>&1
fi
BOOT
} > "$TEMP"
chmod 700 "$TEMP"
mv -f -- "$TEMP" "$TARGET"
trap - EXIT
echo "Démarrage automatique ORION installé : $TARGET"
echo "Active Termux:Boot, ouvre-le une fois, puis autorise Termux à fonctionner en arrière-plan."
