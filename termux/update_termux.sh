#!/data/data/com.termux/files/usr/bin/bash
# Met à jour uniquement le backend et les raccourcis Termux depuis la branche validée.
set -Eeuo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BRANCH="orion/consolidated-ultimate-20261127"
BACKUP_ROOT="$HOME/.orion_runtime/backups"
STAMP="$(date +%Y%m%d-%H%M%S)"
BACKUP="$BACKUP_ROOT/termux-source-$STAMP"

command -v git >/dev/null 2>&1 || {
  echo "Git absent. Installe-le avec : pkg install git"
  exit 2
}
git -C "$ROOT" rev-parse --is-inside-work-tree >/dev/null 2>&1 || {
  echo "Ce dossier n'est pas un dépôt Git : $ROOT"
  exit 2
}
REMOTE_URL="$(git -C "$ROOT" remote get-url origin 2>/dev/null || true)"
[ -n "$REMOTE_URL" ] || {
  echo "Aucun remote 'origin'. Configure le dépôt GitHub avant la mise à jour."
  exit 2
}
case "$REMOTE_URL" in
  *lukebaemmanuel7-jpg/ORION-ULTIMATE*) ;;
  *)
    echo "Le remote origin ne pointe pas vers lukebaemmanuel7-jpg/ORION-ULTIMATE."
    echo "Remote actuel : $REMOTE_URL"
    exit 2
    ;;
esac

mkdir -p "$BACKUP"
chmod 700 "$BACKUP_ROOT" "$BACKUP"
echo "Sauvegarde des sources Termux (hors bases, modèles et données)..."
tar -czf "$BACKUP/termux-source.tar.gz" \
  --exclude='termux/server/data' \
  --exclude='termux/server/.venv' \
  --exclude='*/__pycache__' \
  --exclude='*.gguf' \
  --exclude='*.sqlite' --exclude='*.sqlite3' --exclude='*.db' \
  -C "$ROOT" termux/server termux/widget termux/update_termux.sh
echo "Sauvegarde : $BACKUP/termux-source.tar.gz"

echo "Récupération de la branche $BRANCH..."
git -C "$ROOT" fetch origin "$BRANCH"

echo "Mise à jour des seuls dossiers termux/server et termux/widget..."
git -C "$ROOT" restore --source=FETCH_HEAD --worktree -- termux/server termux/widget termux/update_termux.sh

echo "Installation des dépendances et raccourcis..."
bash "$ROOT/termux/widget/install.sh"

echo
echo "Mise à jour des sources Termux terminée."
echo "Sauvegarde : $BACKUP"
echo "Vérifie $HOME/.config/orion/orion.env (ORION_ROOT et ORION_API_PASSWORD)."
echo "Arrête les anciens services, puis lance orion-start pour la migration des données."
