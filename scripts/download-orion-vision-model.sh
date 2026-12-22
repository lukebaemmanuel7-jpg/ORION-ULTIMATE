#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MODEL_DIR="$ROOT/public/models"
WASM_DIR="$ROOT/public/mediapipe/wasm"
MODEL="$MODEL_DIR/efficientdet_lite0.tflite"
MODEL_URL="https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/float16/1/efficientdet_lite0.tflite"

command -v curl >/dev/null 2>&1 || { echo "curl requis"; exit 2; }
command -v npm >/dev/null 2>&1 || { echo "npm requis : installer d'abord les dépendances du projet"; exit 2; }
mkdir -p "$MODEL_DIR" "$WASM_DIR"

if [[ ! -s "$MODEL" ]]; then
  tmp="$MODEL_DIR/.efficientdet_lite0.tflite.part"
  trap 'rm -f "$tmp"' EXIT
  curl --fail --location --proto '=https' --tlsv1.2 --connect-timeout 15 --max-time 180 \
    --output "$tmp" "$MODEL_URL"
  size="$(wc -c < "$tmp")"
  if (( size < 1000000 || size > 30000000 )); then
    echo "Taille du modèle inattendue : $size octets"; exit 3
  fi
  mv "$tmp" "$MODEL"
  trap - EXIT
fi

PACKAGE_WASM="$ROOT/node_modules/@mediapipe/tasks-vision/wasm"
if [[ ! -d "$PACKAGE_WASM" ]]; then
  echo "Dépendance MediaPipe absente. Exécuter npm install avant ce script."; exit 4
fi
find "$PACKAGE_WASM" -maxdepth 1 -type f \( -name '*.wasm' -o -name '*.js' \) -exec cp -f '{}' "$WASM_DIR/" \;
if ! find "$WASM_DIR" -maxdepth 1 -type f -name '*.wasm' -print -quit | grep -q .; then
  echo "Fichiers WASM MediaPipe introuvables"; exit 5
fi

echo "Moteur MediaPipe prêt."
echo "Modèle : $MODEL"
echo "Runtime WASM : $WASM_DIR"
echo "SHA-256 modèle :"
sha256sum "$MODEL"
