#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
CORE="$ROOT/android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt"
DATA="$ROOT/android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt"
SEARCH="$ROOT/android-app/app/src/main/java/com/orion/assistant/core/OrionUnifiedSearchEngine.kt"
TEST="$ROOT/tools/orion-core-smoke/OrionCoreSmoke.kt"
command -v kotlinc >/dev/null || { echo "BLOCKED: kotlinc introuvable"; exit 2; }
command -v java >/dev/null || { echo "BLOCKED: java introuvable"; exit 2; }
kotlinc "$CORE" "$DATA" "$SEARCH" "$TEST" -include-runtime -d "$TMP/orion-core-smoke.jar"
java -jar "$TMP/orion-core-smoke.jar"
