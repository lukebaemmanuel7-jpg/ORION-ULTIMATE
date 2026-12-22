#!/data/data/com.termux/files/usr/bin/bash
# Transactional installation of ORION Termux:Widget shortcuts.
set -euo pipefail
umask 077

ORION_BIN="$HOME/.orion/bin/orion"
SHORTCUTS="$HOME/.shortcuts"
TASKS="$SHORTCUTS/tasks"

TARGETS=(
  "$SHORTCUTS/ORION.sh"
  "$TASKS/ORION-status.sh"
  "$TASKS/ORION-stop.sh"
)

STAGES=()
EXISTED=(0 0 0)
TOUCHED=(0 0 0)
TXN_DIR=""
TXN_ACTIVE=0
TXN_COMMITTED=0
ROLLBACK_FAILED=0
CLEANUP_FAILED=0

# Secure lock: Python opens without following symlinks and holds it until completion.
if [[ "${ORION_WIDGET_LOCK_HELD:-0}" != "1" ]]; then
  command -v python >/dev/null 2>&1 || {
    echo "Python est requis pour sécuriser le verrou." >&2
    exit 14
  }
  python - "$HOME/.orion-widget-install.lock" "$BASH" "$0" "$@" <<'PYLOCK'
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
    env["ORION_WIDGET_LOCK_HELD"] = "1"
    result = subprocess.run([bash, script, *args], env=env, pass_fds=(fd,))
    raise SystemExit(result.returncode)
except OSError as exc:
    print(f"Impossible de sécuriser le verrou : {exc}", file=sys.stderr)
    raise SystemExit(13)
PYLOCK
  exit $?
fi

cleanup() {
  local result=$?
  local i target backup restore_tmp
  trap - EXIT INT TERM HUP
  set +e

  if [[ "$TXN_ACTIVE" -eq 1 && "$TXN_COMMITTED" -eq 0 ]]; then
    echo "Échec de l'installation Widget : restauration de l'état précédent." >&2

    for ((i=2; i>=0; i--)); do
      [[ "${TOUCHED[$i]}" -eq 1 ]] || continue

      target="${TARGETS[$i]}"
      backup="$TXN_DIR/backup-$i"

      # Ne jamais écrire à travers un lien ni remplacer un objet inattendu.
      if [[ -L "$target" || ( -e "$target" && ! -f "$target" ) ]]; then
        echo "ÉCHEC RESTAURATION : cible devenue non sûre : $target" >&2
        ROLLBACK_FAILED=1
        continue
      fi

      if [[ "${EXISTED[$i]}" -eq 1 ]]; then
        if [[ ! -f "$backup" ]]; then
          echo "ÉCHEC RESTAURATION : sauvegarde absente : $backup" >&2
          ROLLBACK_FAILED=1
          continue
        fi

        restore_tmp="$(mktemp "$(dirname "$target")/.orion-widget-restore.XXXXXX")" || {
          echo "ÉCHEC RESTAURATION : impossible de créer un fichier temporaire pour $target" >&2
          ROLLBACK_FAILED=1
          continue
        }

        if ! cp -p -- "$backup" "$restore_tmp"; then
          echo "ÉCHEC RESTAURATION : copie de sauvegarde impossible : $target" >&2
          rm -f -- "$restore_tmp"
          ROLLBACK_FAILED=1
          continue
        fi

        if ! mv -f -- "$restore_tmp" "$target"; then
          echo "ÉCHEC RESTAURATION : remplacement atomique impossible : $target" >&2
          rm -f -- "$restore_tmp"
          ROLLBACK_FAILED=1
        fi
      else
        if [[ -e "$target" || -L "$target" ]]; then
          if [[ -f "$target" && ! -L "$target" ]]; then
            if ! rm -f -- "$target"; then
              echo "ÉCHEC SUPPRESSION : $target" >&2
              ROLLBACK_FAILED=1
            fi
          else
            echo "ÉCHEC SUPPRESSION : cible devenue non sûre : $target" >&2
            ROLLBACK_FAILED=1
          fi
        fi
      fi
    done
  fi

  # En cas de rollback incomplet, conserver aussi les stages pour diagnostic.
  if [[ "$ROLLBACK_FAILED" -eq 0 ]]; then
    for stage in "${STAGES[@]}"; do
      [[ -n "$stage" ]] || continue
      if ! rm -f -- "$stage"; then
        echo "NETTOYAGE INCOMPLET : impossible de supprimer le stage : $stage" >&2
        CLEANUP_FAILED=1
      fi
    done
  fi

  if [[ -n "$TXN_DIR" ]]; then
    if [[ "$ROLLBACK_FAILED" -eq 0 ]]; then
      if ! rm -rf -- "$TXN_DIR"; then
        echo "NETTOYAGE INCOMPLET : impossible de supprimer le dossier transactionnel : $TXN_DIR" >&2
        CLEANUP_FAILED=1
      fi
    else
      echo "Sauvegardes et stages conservés. Dossier : $TXN_DIR" >&2
      result=1
    fi
  fi

  if [[ "$CLEANUP_FAILED" -eq 1 ]]; then
    result=1
  fi

  exit "$result"
}
on_signal() {
  local signal="$1"
  echo "Signal $signal reçu pendant l'installation Widget." >&2
  case "$signal" in
    INT) exit 130 ;;
    TERM) exit 143 ;;
    HUP) exit 129 ;;
  esac
}

trap cleanup EXIT
trap 'on_signal INT' INT
trap 'on_signal TERM' TERM
trap 'on_signal HUP' HUP

for path in "$HOME/.orion" "$HOME/.orion/bin"; do
  if [[ -L "$path" || ! -d "$path" ]]; then
    echo "Répertoire ORION non sûr : $path" >&2
    exit 3
  fi
done

if [[ -L "$ORION_BIN" || ! -f "$ORION_BIN" || ! -x "$ORION_BIN" ]]; then
  echo "Binaire ORION absent, non régulier ou symbolique : $ORION_BIN" >&2
  exit 2
fi

for path in "$SHORTCUTS" "$TASKS"; do
  if [[ -L "$path" || ( -e "$path" && ! -d "$path" ) ]]; then
    echo "Répertoire de raccourcis non sûr : $path" >&2
    exit 3
  fi
  mkdir -p "$path"
  chmod 700 "$path"
done

# Vérifier les trois cibles avant toute modification.
for target in "${TARGETS[@]}"; do
  if [[ -L "$target" || ( -e "$target" && ! -f "$target" ) ]]; then
    echo "Cible de raccourci non sûre : $target" >&2
    exit 4
  fi

  if [[ -f "$target" ]] &&
     ! grep -Fq "ORION-WIDGET-MANAGED v1" "$target"; then
    echo "Raccourci existant non géré par ORION; conservation : $target" >&2
    exit 5
  fi
done

# Préparer les trois nouveaux fichiers avant de toucher aux cibles.
for target in "${TARGETS[@]}"; do
  stage="$(mktemp "$(dirname "$target")/.orion-widget.XXXXXX")"
  STAGES+=("$stage")
done

cat > "${STAGES[0]}" <<'SCRIPT'
#!/data/data/com.termux/files/usr/bin/bash
# ORION-WIDGET-MANAGED v1
set -euo pipefail
exec "$HOME/.orion/bin/orion" start
SCRIPT

cat > "${STAGES[1]}" <<'SCRIPT'
#!/data/data/com.termux/files/usr/bin/bash
# ORION-WIDGET-MANAGED v1
set -euo pipefail
mkdir -p "$HOME/.orion"
STATUS_FILE="$HOME/.orion/widget-status.json"
if "$HOME/.orion/bin/orion" status > "$STATUS_FILE" 2>&1; then
  if command -v termux-toast >/dev/null 2>&1; then
    termux-toast "ORION : état enregistré"
  fi
else
  result=$?
  if command -v termux-toast >/dev/null 2>&1; then
    termux-toast "ORION : échec du contrôle d'état ($result)"
  fi
  exit "$result"
fi
SCRIPT

cat > "${STAGES[2]}" <<'SCRIPT'
#!/data/data/com.termux/files/usr/bin/bash
# ORION-WIDGET-MANAGED v1
set -euo pipefail
"$HOME/.orion/bin/orion" stop
if command -v termux-toast >/dev/null 2>&1; then
  termux-toast "ORION arrêté"
fi
SCRIPT

for stage in "${STAGES[@]}"; do
  chmod 700 "$stage"
done

# Créer les sauvegardes de toutes les cibles existantes.
TXN_DIR="$(mktemp -d "$SHORTCUTS/.orion-widget-transaction.XXXXXX")"
chmod 700 "$TXN_DIR"

for i in 0 1 2; do
  target="${TARGETS[$i]}"

  # Revalidation juste avant la sauvegarde.
  if [[ -L "$target" || ( -e "$target" && ! -f "$target" ) ]]; then
    echo "Cible devenue non sûre : $target" >&2
    exit 4
  fi

  if [[ -f "$target" ]]; then
    if ! grep -Fq "ORION-WIDGET-MANAGED v1" "$target"; then
      echo "Cible devenue non gérée : $target" >&2
      exit 5
    fi
    cp -p -- "$target" "$TXN_DIR/backup-$i"
    EXISTED[$i]=1
  fi
done

# La transaction commence avant le premier remplacement.
TXN_ACTIVE=1

for i in 0 1 2; do
  target="${TARGETS[$i]}"
  stage="${STAGES[$i]}"

  # Refuser une cible remplacée par un lien ou un fichier non géré.
  if [[ -L "$target" || ( -e "$target" && ! -f "$target" ) ]]; then
    echo "Cible devenue non sûre pendant l'installation : $target" >&2
    exit 4
  fi

  if [[ -f "$target" ]] &&
     ! grep -Fq "ORION-WIDGET-MANAGED v1" "$target"; then
    echo "Cible devenue non gérée pendant l'installation : $target" >&2
    exit 5
  fi

  # Marquer avant mv : un signal peut arriver juste après le remplacement.
  TOUCHED[$i]=1
  mv -f -- "$stage" "$target"
  STAGES[$i]=""
done

TXN_COMMITTED=1
TXN_ACTIVE=0

echo "Raccourcis ORION installés dans $SHORTCUTS et $TASKS."
echo "Dans Android, ajoutez le widget Termux:Widget à l'écran d'accueil."
echo "Le raccourci ORION démarre le runtime au premier plan; gardez sa session Termux active."
