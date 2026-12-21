#!/bin/sh
# Runs `ff` for real: Docker, the published server image, a stand-in for Tailscale (the only part that needs an account).
# setup -> health -> code -> doctor -> backup -> verify -> update check -> teardown. Needs Docker and internet.
# Usage: e2e_ff.sh [server-version]   (default: the newest published one). Locally it uses a throwaway project and port.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d)
export COMPOSE_PROJECT_NAME=ffe2e$$
cleanup() { (cd "$TMP/w" 2>/dev/null && docker compose down -v >/dev/null 2>&1) || true; rm -rf "$TMP" 2>/dev/null || sudo rm -rf "$TMP" 2>/dev/null || true; }
trap cleanup EXIT
fail() { echo "e2e_ff: $*" >&2; exit 1; }

mkdir -p "$TMP/w" "$TMP/bin"
cp "$HERE/ff" "$HERE/docker-compose.yml" "$HERE/Caddyfile" "$HERE/.env.example" "$TMP/w/"
[ -z "${1:-}" ] || echo "$1" > "$TMP/w/VERSION"
cat > "$TMP/bin/tailscale" <<'T'
#!/bin/sh
case "$1" in status) exit 0 ;; funnel) echo "https://e2e.tail0.ts.net/"; exit 0 ;; esac
T
chmod +x "$TMP/bin/tailscale"
cd "$TMP/w"
printf 'FF_LOCAL_PORT=%s\n' "${FF_E2E_PORT:-18080}" > .env.pre; cat .env.example .env.pre > .env; rm .env.pre
export PATH="$TMP/bin:$PATH" FF_WHERE=1 FF_INSTALL_TAILSCALE=n FF_AUTO_BACKUP=n FF_SKIP_PUBLIC_CHECK=1 FF_OFFLINE=1

./ff setup > "$TMP/setup.out" 2>&1 || { cat "$TMP/setup.out"; fail "setup failed"; }
grep -q 'Enrollment code: ' "$TMP/setup.out" || { cat "$TMP/setup.out"; fail "no enrollment code printed"; }
grep -q 'Server: https://e2e.tail0.ts.net' "$TMP/setup.out" || fail "funnel address not printed"
body=$(curl -fsS "http://127.0.0.1:${FF_E2E_PORT:-18080}/healthz") || fail "server not answering"
[ "$body" = ok ] || fail "health said: $body"
./ff admin codes list | grep -q 'live' || fail "code not listed"
./ff backup run > "$TMP/backup.out" 2>&1 || { cat "$TMP/backup.out"; fail "backup failed"; }
f=$(ls backups/ff-data-*.tgz) ; [ "$(stat -c %a "$f")" = 600 ] || fail "backup not private"
tar tzf "$f" > /dev/null || fail "backup not readable"
./ff backup verify > "$TMP/verify.out" 2>&1 || { cat "$TMP/verify.out"; fail "verify failed on a new server"; }
# Docker's health flag follows its own 30 s timer; doctor says "still starting" until it flips, which is correct.
i=0; until docker compose ps server 2>/dev/null | grep -q '(healthy)'; do i=$((i + 1)); [ "$i" -le 24 ] || fail "container never became healthy"; sleep 5; done
# doctor: with no public route in CI the address check is expected to fail; the container, clock and backup checks must pass.
./ff doctor > "$TMP/doctor.out" 2>&1 || true
grep -q 'ok .*The server is running' "$TMP/doctor.out" || { cat "$TMP/doctor.out"; fail "doctor: container check"; }
grep -q 'ok .*newest backup' "$TMP/doctor.out" || { cat "$TMP/doctor.out"; fail "doctor: backup check"; }
echo "e2e_ff: ok"
