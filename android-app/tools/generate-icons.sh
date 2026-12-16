#!/usr/bin/env bash
# ORION PWA — Render the canonical SVG master into manifest-sized PNG icons.
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd)"
SOURCE="$ANDROID_ROOT/assets/icon-source.svg"
OUTPUT_DIR="$ANDROID_ROOT/app/src/main/assets"

[[ -f "$SOURCE" ]] || { echo "Missing SVG source: $SOURCE" >&2; exit 1; }
mkdir -p "$OUTPUT_DIR"

if command -v rsvg-convert >/dev/null 2>&1; then
  rsvg-convert -w 192 -h 192 "$SOURCE" -o "$OUTPUT_DIR/icon-192.png"
  rsvg-convert -w 512 -h 512 "$SOURCE" -o "$OUTPUT_DIR/icon-512.png"
elif command -v inkscape >/dev/null 2>&1; then
  inkscape "$SOURCE" --export-type=png --export-filename="$OUTPUT_DIR/icon-192.png" --export-width=192 --export-height=192
  inkscape "$SOURCE" --export-type=png --export-filename="$OUTPUT_DIR/icon-512.png" --export-width=512 --export-height=512
elif command -v magick >/dev/null 2>&1; then
  magick "$SOURCE" -resize 192x192 "$OUTPUT_DIR/icon-192.png"
  magick "$SOURCE" -resize 512x512 "$OUTPUT_DIR/icon-512.png"
elif command -v convert >/dev/null 2>&1; then
  convert "$SOURCE" -resize 192x192 "$OUTPUT_DIR/icon-192.png"
  convert "$SOURCE" -resize 512x512 "$OUTPUT_DIR/icon-512.png"
else
  echo "Install one of: librsvg (rsvg-convert), Inkscape, or ImageMagick." >&2
  exit 1
fi

for icon in "$OUTPUT_DIR/icon-192.png" "$OUTPUT_DIR/icon-512.png"; do
  [[ -s "$icon" ]] || { echo "Icon generation failed: $icon" >&2; exit 1; }
done
file "$OUTPUT_DIR/icon-192.png" "$OUTPUT_DIR/icon-512.png"
echo "PWA icons generated successfully."
