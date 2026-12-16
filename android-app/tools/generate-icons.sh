#!/usr/bin/env bash
# Compatibility entry point. Keep one canonical PWA icon generator.
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd)"
exec "$ANDROID_ROOT/scripts/generate-pwa-icons.sh" "$@"
