#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
pkg update -y
pkg install -y python rust clang openssl libffi pkg-config
python -m pip install --upgrade pip
python -m pip install -r requirements.txt
mkdir -p data/security data/task_engine
chmod 700 data data/security data/task_engine
printf '\nInstallation ORION 3.0 terminée. Lance ./start_orion_termux.sh\n'
