#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

SOURCE_DIR="$(cd "$(dirname "$0")" && pwd)"
DEST="$HOME/orion-bridge"
BIN="$PREFIX/bin"

pkg install -y python
termux-setup-storage

test -s "$SOURCE_DIR/server.py" || {
  echo "ERREUR: server.py doit se trouver à côté de install.sh."
  exit 1
}

mkdir -p "$DEST" "$HOME/storage/shared/ORION_DATA" "$BIN"
chmod 700 "$DEST"
cp "$SOURCE_DIR/server.py" "$DEST/server.py"
chmod 700 "$DEST/server.py"

cat > "$BIN/orion-bridge-start" <<'START'
#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
DIR="$HOME/orion-bridge"
PID="$DIR/bridge.pid"
LOG="$DIR/bridge.log"
if [ -f "$PID" ] && kill -0 "$(cat "$PID")" 2>/dev/null; then
  echo "ORION Bridge fonctionne déjà (PID $(cat "$PID"))."
  exit 0
fi
rm -f "$PID"
nohup python "$DIR/server.py" >> "$LOG" 2>&1 &
echo "$!" > "$PID"
sleep 1
if kill -0 "$(cat "$PID")" 2>/dev/null; then
  echo "ORION Bridge démarré sur 127.0.0.1:8765."
  echo "Jeton d'appairage réel: exécute orion-bridge-token pour l'afficher."
else
  echo "Échec du démarrage. Consulte: $LOG"
  rm -f "$PID"
  exit 1
fi
START

cat > "$BIN/orion-bridge-stop" <<'STOP'
#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
DIR="$HOME/orion-bridge"
PID="$DIR/bridge.pid"
if [ ! -f "$PID" ]; then echo "ORION Bridge déjà arrêté."; exit 0; fi
P="$(cat "$PID")"
if kill -0 "$P" 2>/dev/null; then
  ARGS="$(ps -p "$P" -o args= 2>/dev/null || true)"
  case "$ARGS" in *"$DIR/server.py"*) kill "$P" ;; *) echo "PID non reconnu; aucun processus arrêté."; rm -f "$PID"; exit 1 ;; esac
fi
rm -f "$PID"
echo "ORION Bridge arrêté. ORION Android reste autonome."
STOP

cat > "$BIN/orion-bridge-status" <<'STATUS'
#!/data/data/com.termux/files/usr/bin/bash
DIR="$HOME/orion-bridge"
PID="$DIR/bridge.pid"
if [ -f "$PID" ] && kill -0 "$(cat "$PID")" 2>/dev/null; then
  echo "ACTIF — PID $(cat "$PID") — 127.0.0.1:8765"
else
  echo "ARRÊTÉ"
fi
STATUS

cat > "$BIN/orion-bridge-token" <<'TOKEN'
#!/data/data/com.termux/files/usr/bin/bash
cat "$HOME/.orion_bridge/token"
TOKEN

chmod 700 "$BIN/orion-bridge-start" "$BIN/orion-bridge-stop" "$BIN/orion-bridge-status" "$BIN/orion-bridge-token"

echo
echo "Installation ORION Bridge terminée."
echo "Dossier partagé: $HOME/storage/shared/ORION_DATA"
echo "Démarrer: orion-bridge-start"
echo "État:     orion-bridge-status"
echo "Jeton:    orion-bridge-token (affiche le vrai jeton généré)"
echo "Arrêter:  orion-bridge-stop"
echo "Le serveur écoute uniquement sur 127.0.0.1; aucun accès LAN n'est ouvert."
