#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
START="$ROOT/termux-runtime/bin/orion-android-start.sh"
STOP="$ROOT/termux-runtime/bin/orion-android-stop.sh"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
fail() { echo "FAIL: $*" >&2; exit 1; }
make_cli() {
  local status="$1"
  mkdir -p "$TMP/home/.orion/bin"
  cat > "$TMP/home/.orion/bin/orion" <<EOF
#!/usr/bin/env bash
echo "cli:\$1" >> "$TMP/cli.log"
exit $status
EOF
  chmod +x "$TMP/home/.orion/bin/orion"
}
make_server() {
  local action="$1" status="$2"
  mkdir -p "$TMP/server/current/bin"
  cat > "$TMP/server/current/bin/$action.sh" <<EOF
#!/usr/bin/env bash
echo "server:$action" >> "$TMP/server.log"
exit $status
EOF
  chmod +x "$TMP/server/current/bin/$action.sh"
}
reset_case() {
  rm -rf "$TMP/home" "$TMP/server" "$TMP/cli.log" "$TMP/server.log"
  mkdir -p "$TMP/home"
}
reset_case; make_cli 0; make_server start 17
HOME="$TMP/home" ORION_SERVER_HOME="$TMP/server" bash "$START" || fail "optional server failure blocked runtime start"
grep -q '^cli:start$' "$TMP/cli.log" || fail "runtime start was not called"
grep -q '^server:start$' "$TMP/server.log" || fail "server start was not attempted"
reset_case; make_cli 31; make_server start 0
set +e
HOME="$TMP/home" ORION_SERVER_HOME="$TMP/server" bash "$START"
status=$?
set -e
[[ "$status" -eq 31 ]] || fail "runtime start failure status was not preserved"
[[ ! -e "$TMP/server.log" ]] || fail "server started after runtime startup failed"
reset_case; make_cli 0; make_server stop 23
set +e
HOME="$TMP/home" ORION_SERVER_HOME="$TMP/server" bash "$STOP"
status=$?
set -e
[[ "$status" -eq 23 ]] || fail "server stop failure status was not reported"
grep -q '^cli:stop$' "$TMP/cli.log" || fail "runtime stop was skipped after server stop failure"
reset_case; make_cli 32; make_server stop 0
set +e
HOME="$TMP/home" ORION_SERVER_HOME="$TMP/server" bash "$STOP"
status=$?
set -e
[[ "$status" -eq 32 ]] || fail "runtime stop failure status was not preserved"
echo "Android launcher integration tests passed."
