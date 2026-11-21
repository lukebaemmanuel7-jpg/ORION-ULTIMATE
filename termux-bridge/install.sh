#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
pkg install -y python
termux-setup-storage
mkdir -p "$HOME/.orion_bridge"
chmod 700 "$HOME/.orion_bridge"
echo "Installation prête. Démarrage: python ~/orion-bridge/server.py"
echo "Le serveur écoute exclusivement sur 127.0.0.1."
