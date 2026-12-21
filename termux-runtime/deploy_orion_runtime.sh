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

# Secure lock: Python opens without following symlinks and holds it until completion.
if [[ "${ORION_DEPLOY_LOCK_HELD:-0}" != "1" ]]; then
  command -v python >/dev/null 2>&1 || {
    echo "Python est requis pour sécuriser le verrou." >&2
    exit 14
  }
  python - "$HOME/.orion-deploy.lock" "$BASH" "$0" "$@" <<'PYLOCK'
import os
import sys
import stat
import fcntl
import subprocess

path, bash, script, *args = sys.argv[1:]

if not hasattr(os, "O_NOFOLLOW"):
    print("O_NOFOLLOW indisponible : verrouillage refusé.", file=sys.stderr)
    raise SystemExit(13)

try:
    fd = os.open(path, os.O_CREAT | os.O_RDWR | os.O_NOFOLLOW, 0o600)
    if not stat.S_ISREG(os.fstat(fd).st_mode):
        print("Le fichier de verrouillage n'est pas régulier.", file=sys.stderr)
        raise SystemExit(13)
    os.fchmod(fd, 0o600)
    try:
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        print("Une opération ORION similaire est déjà en cours.", file=sys.stderr)
        raise SystemExit(75)

    env = os.environ.copy()
    env["ORION_DEPLOY_LOCK_HELD"] = "1"
    result = subprocess.run([bash, script, *args], env=env, pass_fds=(fd,))
    raise SystemExit(result.returncode)
except OSError as exc:
    print(f"Impossible de sécuriser le verrou : {exc}", file=sys.stderr)
    raise SystemExit(13)
PYLOCK
  exit $?
fi

WRAPPERS=(orion orion-android-start.sh orion-android-stop.sh)
WRAPPER_TEMPS=()
WRAPPER_BACKUPS=()

TRANSACTION_ACTIVE=0
TRANSACTION_COMMITTED=0
ROLLBACK_FAILED=0

cleanup() {
  local tmp

  # Never destroy recovery material after a failed rollback.
  if [[ "$ROLLBACK_FAILED" == 1 ]]; then
    echo "Récupération incomplète : staging et sauvegardes conservés." >&2
    return 0
  fi

  for tmp in "${WRAPPER_TEMPS[@]}"; do
    [[ ! -e "$tmp" ]] || rm -f -- "$tmp" || ROLLBACK_FAILED=1
  done

  if [[ "$ROLLBACK_FAILED" == 0 && -d "$STAGE" ]]; then
    rm -rf -- "$STAGE" || ROLLBACK_FAILED=1
  fi
}

rollback_deployment() {
  local i launcher target backup temp

  echo "Déploiement interrompu : restauration de l'installation précédente..." >&2

  # Restore launchers in reverse installation order.
  for ((i=${#WRAPPERS[@]}-1; i>=0; i--)); do
    launcher="${WRAPPERS[$i]}"
    target="$BIN_DEST/$launcher"
    backup="${WRAPPER_BACKUPS[$i]:-}"
    temp="${WRAPPER_TEMPS[$i]:-}"

    if [[ -n "$backup" && -e "$backup" ]]; then
      if [[ -e "$target" || -L "$target" ]]; then
        if ! rm -f -- "$target"; then
          echo "ERREUR : impossible de retirer le nouveau lanceur $target" >&2
          ROLLBACK_FAILED=1
          continue
        fi
      fi

      if ! mv -- "$backup" "$target"; then
        echo "ERREUR : restauration manuelle requise pour $target (sauvegarde : $backup)" >&2
        ROLLBACK_FAILED=1
      fi
    elif [[ -n "$temp" && ! -e "$temp" && ( -e "$target" || -L "$target" ) ]]; then
      # The staged file disappeared: its move to the target completed.
      if ! rm -f -- "$target"; then
        echo "ERREUR : impossible de retirer le nouveau lanceur $target" >&2
        ROLLBACK_FAILED=1
      fi
    fi
  done

  # Restore the previous runtime. The filesystem state is authoritative:
  # a signal may arrive after mv succeeds but before a shell flag is updated.
  if [[ -e "$BACKUP" ]]; then
    local runtime_failed=0

    if [[ -e "$RUNTIME_DEST" || -L "$RUNTIME_DEST" ]]; then
      if [[ -e "$STAGE" ]]; then
        echo "ERREUR : runtime et staging coexistent ; restauration automatique interrompue." >&2
        runtime_failed=1
      elif ! mv -- "$RUNTIME_DEST" "$STAGE"; then
        echo "ERREUR : impossible de mettre le nouveau runtime en staging." >&2
        runtime_failed=1
      fi
    fi

    if [[ "$runtime_failed" == 0 ]]; then
      if ! mv -- "$BACKUP" "$RUNTIME_DEST"; then
        echo "ERREUR : impossible de restaurer le runtime depuis $BACKUP" >&2
        runtime_failed=1
      fi
    fi

    if [[ "$runtime_failed" == 1 ]]; then
      ROLLBACK_FAILED=1
    fi
  elif [[ ! -e "$STAGE" && ( -e "$RUNTIME_DEST" || -L "$RUNTIME_DEST" ) ]]; then
    # There was no previous runtime; remove the newly installed one safely.
    if ! mv -- "$RUNTIME_DEST" "$STAGE"; then
      echo "ERREUR : impossible de retirer le runtime nouvellement installé." >&2
      ROLLBACK_FAILED=1
    fi
  fi

  if [[ "$ROLLBACK_FAILED" == 0 ]]; then
    TRANSACTION_ACTIVE=0
    echo "Restauration terminée." >&2
  else
    echo "ATTENTION : restauration incomplète. Ne supprime pas les sauvegardes." >&2
  fi
}

on_exit() {
  local status=$1
  trap - EXIT INT TERM HUP
  set +e

  if [[ "$TRANSACTION_ACTIVE" == 1 && "$TRANSACTION_COMMITTED" == 0 ]]; then
    rollback_deployment
  fi

  cleanup

  if [[ "$ROLLBACK_FAILED" == 1 ]]; then
    status=1
  fi

  exit "$status"
}

on_signal() {
  local signal_name=$1 exit_code=$2
  echo "Signal $signal_name reçu : arrêt sécurisé demandé." >&2
  trap - INT TERM HUP
  exit "$exit_code"
}

trap 'on_exit $?' EXIT
trap 'on_signal INT 130' INT
trap 'on_signal TERM 143' TERM
trap 'on_signal HUP 129' HUP

if [[ -L "$ORION_HOME" || -L "$RUNTIME_DEST" || -L "$BIN_DEST" ]]; then
  echo "Lien symbolique détecté dans le chemin d'installation ORION; déploiement refusé." >&2
  exit 11
fi

mkdir -p "$ORION_HOME" "$BIN_DEST"
chmod 700 "$ORION_HOME" "$BIN_DEST"

if [[ -e "$STAGE" || -L "$STAGE" || -e "$BACKUP" || -L "$BACKUP" ]]; then
  echo "Chemin de staging ou de sauvegarde déjà existant; déploiement refusé." >&2
  exit 12
fi

mkdir -m 700 "$STAGE"

tar -C "$SOURCE_DIR" \
  --exclude='./$HOME' \
  --exclude='./$HOME/**' \
  --exclude='*/__pycache__' \
  --exclude='*.pyc' \
  --exclude='*.bak*' \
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

for required in \
  start_orion_termux.py \
  orion_adaptive_qwen.py \
  orion_termux_control.py \
  orion_bridge_auth.py \
  orion_memory_crypto.py \
  orion_memory.py \
  orion_memory_service.py \
  orion_qwen_supervisor.py \
  orion_termux_runtime.py \
  install_orion_widget.sh \
  bin/orion \
  bin/orion-android-start.sh \
  bin/orion-android-stop.sh
do
  [[ -f "$STAGE/$required" ]] || {
    echo "Fichier runtime requis absent : $required" >&2
    exit 14
  }
done

# Preflight all launcher destinations and stage replacements before mutation.
for i in "${!WRAPPERS[@]}"; do
  launcher="${WRAPPERS[$i]}"
  source="$STAGE/bin/$launcher"
  target="$BIN_DEST/$launcher"
  backup="$target.backup.$STAMP"
  temp="$BIN_DEST/.orion-launcher.new.$$.$i"

  [[ -f "$source" ]] || {
    echo "Lanceur source absent : $source" >&2
    exit 17
  }
  [[ ! -L "$target" && ( ! -e "$target" || -f "$target" ) ]] || {
    echo "Refus de remplacer une cible non régulière : $target" >&2
    exit 18
  }
  [[ ! -e "$backup" && ! -L "$backup" && ! -e "$temp" && ! -L "$temp" ]] || {
    echo "Sauvegarde ou fichier temporaire déjà présent : $target" >&2
    exit 19
  }

  # Register recovery paths before creating the temporary launcher.
  WRAPPER_TEMPS+=("$temp")
  WRAPPER_BACKUPS+=("$backup")
  install -m 700 "$source" "$temp"
done

# From this point onward, every exit or catchable signal triggers rollback.
TRANSACTION_ACTIVE=1

if [[ -e "$RUNTIME_DEST" ]]; then
  [[ -d "$RUNTIME_DEST" ]] || {
    echo "La destination runtime existe mais n'est pas un dossier." >&2
    exit 15
  }
  mv -- "$RUNTIME_DEST" "$BACKUP"
fi

mv -- "$STAGE" "$RUNTIME_DEST"

for i in "${!WRAPPERS[@]}"; do
  launcher="${WRAPPERS[$i]}"
  target="$BIN_DEST/$launcher"
  backup="${WRAPPER_BACKUPS[$i]}"
  temp="${WRAPPER_TEMPS[$i]}"

  if [[ -f "$target" ]]; then
    mv -- "$target" "$backup"
  fi

  mv -- "$temp" "$target"
done

if ! bash "$RUNTIME_DEST/install_orion_widget.sh"; then
  echo "ERREUR : installation Termux:Widget échouée ; annulation du déploiement global." >&2
  exit 20
fi

# Commit only after runtime, launchers and widget step have completed.
TRANSACTION_COMMITTED=1
TRANSACTION_ACTIVE=0

echo "Runtime ORION déployé : $RUNTIME_DEST"
echo "Lanceurs Android/Termux installés : $BIN_DEST"
[[ ! -d "$BACKUP" ]] || echo "Ancienne version conservée : $BACKUP"
echo "Aucune mémoire, base de données, configuration .orion-env ou GGUF n'a été déplacé ou supprimé."
echo "Le test final sur l'appareil reste une étape distincte et n'a pas été lancé."
