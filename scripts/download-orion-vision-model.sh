#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MODEL_DIR="$ROOT/public/models"
WASM_DIR="$ROOT/public/mediapipe/wasm"
TESS_DIR="$ROOT/public/tesseract"
TESS_CORE_DIR="$TESS_DIR/core"
TESS_DATA_DIR="$ROOT/public/tessdata"
MODEL="$MODEL_DIR/efficientdet_lite0.tflite"
MODEL_URL="https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/float16/1/efficientdet_lite0.tflite"

command -v curl >/dev/null 2>&1 || { echo "curl requis"; exit 2; }
command -v npm >/dev/null 2>&1 || { echo "npm requis : installer d'abord les dépendances du projet"; exit 2; }
mkdir -p "$MODEL_DIR" "$WASM_DIR" "$TESS_CORE_DIR" "$TESS_DATA_DIR"

if [[ ! -s "$MODEL" ]]; then
  tmp="$MODEL_DIR/.efficientdet_lite0.tflite.part"
  trap 'rm -f "$tmp"' EXIT
  curl --fail --location --proto '=https' --tlsv1.2 --connect-timeout 15 --max-time 180 \
    --output "$tmp" "$MODEL_URL"
  size="$(wc -c < "$tmp")"
  if (( size < 1000000 || size > 30000000 )); then
    echo "Taille du modèle inattendue : $size octets"; exit 3
  fi
  magic="$(od -An -tc -j4 -N4 "$tmp" | tr -d ' \n')"
  if [[ "$magic" != "TFL3" ]]; then echo "Signature TFLite invalide"; exit 8; fi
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

WORKER_SOURCE="$ROOT/node_modules/tesseract.js/dist/worker.min.js"
CORE_SOURCE="$ROOT/node_modules/tesseract.js-core"
if [[ ! -f "$WORKER_SOURCE" || ! -d "$CORE_SOURCE" ]]; then
  echo "Fichiers d’exécution Tesseract introuvables dans node_modules"; exit 6
fi
cp -f "$WORKER_SOURCE" "$TESS_DIR/worker.min.js"
find "$CORE_SOURCE" -maxdepth 1 -type f \( -name '*.wasm.js' -o -name '*.wasm' \) -exec cp -f '{}' "$TESS_CORE_DIR/" \;
for lang in eng fra; do
  target="$TESS_DATA_DIR/$lang.traineddata"
  if [[ ! -s "$target" ]]; then
    curl --fail --location --proto '=https' --tlsv1.2 --connect-timeout 15 --max-time 180 \
      --output "$target.part" "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/$lang.traineddata"
    size="$(wc -c < "$target.part")"
    if (( size < 1000000 || size > 30000000 )); then
      rm -f "$target.part"; echo "Données OCR $lang invalides"; exit 7
    fi
    mv "$target.part" "$target"
  fi
done

echo "Moteurs visuel et OCR prêts."
echo "Modèle : $MODEL"
echo "Runtime WASM : $WASM_DIR"
echo "Tesseract : $TESS_DATA_DIR (anglais + français)"
echo "SHA-256 modèle :"
sha256sum "$MODEL"
