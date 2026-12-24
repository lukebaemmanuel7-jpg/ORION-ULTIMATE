#!/data/data/com.termux/files/usr/bin/bash
# Non-destructive Termux dependency checker/installer. Never downloads GGUF models.
set -euo pipefail
umask 077

ROOT="$(cd "$(dirname "$0")" && pwd)"
INSTALL=0
ENABLE_PDF=0
ENABLE_OCR=0
ENABLE_VOICE=0
ENABLE_KIWIX=0
for arg in "$@"; do
  case "$arg" in
    --install) INSTALL=1 ;;
    --pdf) ENABLE_PDF=1 ;;
    --ocr) ENABLE_OCR=1 ;;
    --voice) ENABLE_VOICE=1 ;;
    --kiwix) ENABLE_KIWIX=1 ;;
    -h|--help) echo "Usage: bash install_orion_termux.sh [--install] [--pdf] [--ocr] [--voice] [--kiwix]"; exit 0 ;;
    *) echo "Option inconnue: $arg" >&2; exit 2 ;;
  esac
done

if [[ "${PREFIX:-}" != "/data/data/com.termux/files/usr" ]] || ! command -v pkg >/dev/null 2>&1; then
  echo "Cet installateur doit être exécuté dans Termux Android." >&2
  exit 10
fi

missing=()
if ! command -v python >/dev/null 2>&1; then missing+=(python); fi
if ! command -v sha256sum >/dev/null 2>&1; then missing+=(coreutils); fi
if ! python -c 'import cryptography' >/dev/null 2>&1; then missing+=(python-cryptography); fi
if [[ "$ENABLE_VOICE" -eq 1 ]] && { ! command -v termux-speech-to-text >/dev/null 2>&1 || ! command -v termux-tts-speak >/dev/null 2>&1 || ! command -v termux-notification >/dev/null 2>&1; }; then missing+=(termux-api); fi
if [[ "$ENABLE_OCR" -eq 1 ]]; then
  command -v pdftoppm >/dev/null 2>&1 || missing+=(poppler)
  command -v tesseract >/dev/null 2>&1 || missing+=(tesseract)
fi

if [[ "${#missing[@]}" -gt 0 ]]; then
  echo "Paquets Termux manquants : ${missing[*]}"
  if [[ "$INSTALL" -ne 1 ]]; then
    echo "Relancez avec --install pour installer les paquets manquants."
    exit 11
  fi
  pkg install -y "${missing[@]}"
fi

if ! command -v python >/dev/null 2>&1; then
  echo "Python reste indisponible après installation." >&2
  exit 12
fi

if ! python -c 'import sys; raise SystemExit(0 if sys.version_info >= (3, 10) else 1)'; then
  echo "Python 3.10 ou supérieur est requis par ORION (syntaxe/type hints modernes)." >&2
  exit 18
fi

if [[ "$INSTALL" -eq 1 ]]; then
  python -m pip install -r "$ROOT/requirements-sync.txt"
  if [[ "$ENABLE_PDF" -eq 1 ]]; then python -m pip install pypdf; fi
  if [[ "$ENABLE_KIWIX" -eq 1 ]]; then
    # The native reader is optional. Never attempt a source build on Termux:
    # an unavailable Android/Python wheel must not block catalogue/download use.
    if python -m pip install --only-binary=:all: -r "$ROOT/requirements-kiwix.txt"; then
      echo "Dépendance du lecteur ZIM installée (vérification native ci-dessous)."
    else
      echo "AVERTISSEMENT : aucune roue libzim compatible ; catalogue et acquisition Kiwix restent disponibles." >&2
    fi
  fi
fi

echo "== Vérification des dépendances ORION =="
python --version
if python -c 'import cryptography' >/dev/null 2>&1; then
  echo "cryptography : OK"
else
  echo "cryptography : MANQUANT (requirements-sync.txt)" >&2
  exit 13
fi
if [[ "$ENABLE_PDF" -eq 1 ]]; then
  python -c 'import pypdf' || { echo "pypdf indisponible." >&2; exit 14; }
  echo "PDF pypdf : OK"
fi
if [[ "$ENABLE_KIWIX" -eq 1 ]]; then
  if python -c "from libzim.reader import Archive" >/dev/null 2>&1; then
    echo "Lecteur ZIM natif libzim : OK (sans kiwix-serve)"
  else
    echo "AVERTISSEMENT : lecteur natif libzim indisponible ; catalogue et acquisition restent utilisables." >&2
  fi
fi
if [[ "$ENABLE_OCR" -eq 1 ]]; then
  command -v pdftoppm >/dev/null || { echo "pdftoppm indisponible." >&2; exit 15; }
  command -v tesseract >/dev/null || { echo "tesseract indisponible." >&2; exit 15; }
  OCR_LANGUAGES="$(tesseract --list-langs 2>/dev/null)"
  if ! grep -Eq '^(eng|fra)$' <<< "$OCR_LANGUAGES"; then
    echo "Données Tesseract fra ou eng manquantes." >&2
    exit 16
  fi
  if grep -qx "fra" <<< "$OCR_LANGUAGES" && grep -qx "eng" <<< "$OCR_LANGUAGES"; then
    echo "OCR Poppler/Tesseract fra+eng : OK"
  elif grep -qx "fra" <<< "$OCR_LANGUAGES"; then
    echo "AVERTISSEMENT : OCR disponible en français (fra) seulement."
  else
    echo "AVERTISSEMENT : OCR disponible en anglais (eng) seulement."
  fi
fi
if [[ "$ENABLE_VOICE" -eq 1 ]]; then
  for command_name in termux-speech-to-text termux-tts-speak termux-notification; do
    command -v "$command_name" >/dev/null 2>&1 || {
      echo "Commande Termux:API indisponible après vérification : $command_name" >&2
      exit 17
    }
  done
  echo "Commandes Termux:API : OK"
fi

echo "Termux ORION : dépendances vérifiées."
echo "Le GGUF et llama-server ne sont ni téléchargés ni remplacés par ce script."
if [[ "$ENABLE_VOICE" -eq 1 ]]; then echo "Installez séparément l’application Android Termux:API et accordez l’accès micro si vous utilisez la voix."; fi
