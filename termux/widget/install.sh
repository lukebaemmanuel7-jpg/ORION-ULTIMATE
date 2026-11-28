#!/data/data/com.termux/files/usr/bin/bash
set -Eeuo pipefail

SOURCE_DIR="$(cd "$(dirname "$0")" && pwd)"
SHORTCUTS="$HOME/.shortcuts"
TASKS="$SHORTCUTS/tasks"
CONFIG_DIR="$HOME/.config/orion"
CONFIG="$CONFIG_DIR/orion.env"
RUNTIME="$HOME/.orion_runtime"

pkg install -y python python-cryptography python-lxml curl coreutils findutils termux-tools termux-api
mkdir -p "$SHORTCUTS" "$TASKS" "$CONFIG_DIR" "$RUNTIME/data" "$RUNTIME/logs" "$RUNTIME/pids"
python -m venv --system-site-packages "$RUNTIME/venv"
"$RUNTIME/venv/bin/python" -m pip install --upgrade pip
"$RUNTIME/venv/bin/python" -m pip install \
  'pypdf>=4.2.0,<6' \
  'python-docx>=1.1.0,<2' \
  'beautifulsoup4>=4.12.0,<5'
"$RUNTIME/venv/bin/python" - <<'PY'
import sys
try:
    import cryptography
    version = tuple(int(part) for part in cryptography.__version__.split(".")[:2])
except Exception as exc:
    print("Dépendance cryptography indisponible:", type(exc).__name__, file=sys.stderr)
    raise SystemExit(1)
if not (version >= (42, 0) and version < (49, 0)):
    print(
        "Version cryptography incompatible:", cryptography.__version__,
        "(attendu >=42,<49). Exécute pkg upgrade python-cryptography.",
        file=sys.stderr,
    )
    raise SystemExit(1)
print("Dépendance cryptography:", cryptography.__version__, "OK")
PY
chmod 700 "$CONFIG_DIR" "$RUNTIME" "$RUNTIME/data" "$RUNTIME/venv" "$RUNTIME/logs" "$RUNTIME/pids"

for name in orion-start orion-chat orion-stop orion-status orion-doctor orion-voice; do
  [ -f "$SOURCE_DIR/$name" ] || { echo "Script manquant: $SOURCE_DIR/$name"; exit 1; }
  install -m 700 "$SOURCE_DIR/$name" "$SHORTCUTS/$name"
done
install -m 700 "$SOURCE_DIR/orion-stop" "$TASKS/orion-stop"
install -m 700 "$SOURCE_DIR/orion-status" "$TASKS/orion-status"

# Détection sans écraser la configuration existante.
ROOT_CANDIDATE=""
for candidate in \
  "$(cd "$SOURCE_DIR/../.." && pwd)" \
  "$HOME/ORION_ULTIMATE_3.0_MOBILE_READY" \
  "$HOME/storage/downloads/ORION-ULTIMATE-3.0-TERMUX/ORION-ULTIMATE-3.0-TERMUX" \
  "$HOME/storage/shared/Download/ORION-ULTIMATE-3.0-TERMUX/ORION-ULTIMATE-3.0-TERMUX"; do
  if [ -f "$candidate/termux/server/api.py" ] || [ -f "$candidate/server.py" ]; then ROOT_CANDIDATE="$candidate"; break; fi
done

if [ ! -f "$CONFIG" ]; then
  cat > "$CONFIG" <<EOF
# Configuration privée ORION. Ne partage jamais ce fichier.
ORION_ROOT="${ROOT_CANDIDATE:-}"
ORION_API_URL="http://127.0.0.1:8002"
ORION_API_HEALTH_URL="http://127.0.0.1:8002/health"
ORION_API_PORT="8002"
ORION_LLM_HEALTH_URL="http://127.0.0.1:8080/health"
ORION_UI_URL="http://127.0.0.1:8788/"
ORION_UI_PORT="8788"
ORION_UI_DIR=""
ORION_LLM_BIN=""
ORION_MODEL_PATH=""
ORION_LLM_CONTEXT=""
ORION_LLM_THREADS=""
ORION_CONTROL_SCRIPT=""
ORION_CONTROL_HEALTH_URL=""
ORION_API_USERNAME="admin"
# Définis un mot de passe fort (12 caractères minimum) avant le premier ORION-START.
ORION_API_PASSWORD=""
# Scan hebdomadaire limité au dossier Documents du stockage Android partagé.
ORION_SCAN_DIRS="$HOME/storage/shared/Documents"
ORION_WEEKLY_RESEARCH_TOPICS="intelligence artificielle;Android;cybersécurité défensive"
ORION_MAINTENANCE_INTERVAL_DAYS="7"
EOF
  chmod 600 "$CONFIG"
fi

echo
echo "=== Installation des raccourcis ORION terminée ==="
echo "Dossier des raccourcis: $SHORTCUTS"
if [ -n "$ROOT_CANDIDATE" ]; then
  echo "Projet détecté: $ROOT_CANDIDATE"
else
  echo "Projet non détecté automatiquement."
  echo "Ouvre $CONFIG et renseigne ORION_ROOT avec la racine du dépôt (termux/server/api.py) ou le dossier de ton server.py historique."
fi
if [ ! -d "$HOME/storage/shared" ]; then
  echo "Autorisation de stockage non configurée : exécute termux-setup-storage et accepte la permission Android."
fi
echo "Puis ajoute le widget Termux:Widget à l'écran d'accueil."
echo "Sélectionne ORION-START pour le démarrage complet."
echo "ORION-STATUS vérifie les services; ORION-STOP les arrête."
echo "Configure ORION_API_PASSWORD (12 caractères minimum) dans $CONFIG avant le premier ORION-START."
