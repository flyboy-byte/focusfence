#!/bin/sh
# Checks the `ff` helper's decisions with stand-in docker, curl and tailscale in a scratch folder. No Docker, no network.
# shellcheck disable=SC2016
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
fail() { echo "test_ff: $*" >&2; cat "$TMP/out" >&2 2>/dev/null || true; exit 1; }

mkdir -p "$TMP/stubs" "$TMP/work"
cp "$HERE/ff" "$HERE/.env.example" "$HERE/docker-compose.yml" "$TMP/work/" 2>/dev/null || cp "$HERE/ff" "$HERE/docker-compose.yml" "$TMP/work/"
[ -f "$TMP/work/.env.example" ] || : > "$TMP/work/.env.example"
echo 2.0.0 > "$TMP/work/VERSION"
stub() { printf '#!/bin/sh\n%s\n' "$2" > "$TMP/stubs/$1"; chmod +x "$TMP/stubs/$1"; }

# docker: records what it was asked, answers `compose version` and `info`. `compose up` fails while FF_BAD_UP names the
# pinned version in .env, which is how a bad release is imitated.
stub docker 'echo "docker $*" >> "$FF_LOG"
case "$1 $2" in
  "compose version") exit 0 ;;
  "compose up") v=$(sed -n "s/^FF_VERSION=//p" .env | tail -n 1); [ "$v" = "${FF_BAD_UP:-}" ] && exit 1; exit 0 ;;
  "compose ps") echo cid123 ;;
esac
case "$1" in info) exit 0 ;; inspect) echo x ;; run) exit 0 ;; esac
exit 0'
# curl: health answers ok unless the URL is listed in FF_DEAD; the version list says 2.1.0 is out.
stub curl 'echo "curl $*" >> "$FF_LOG"
for a in "$@"; do last=$a; done
case " ${FF_DEAD:-} " in *" $last "*) exit 22 ;; esac
case "$last" in
  *api.github.com/repos*) printf "\"tag_name\": \"server-v2.1.0\"\n\"tag_name\": \"server-v2.0.0\"\n\"tag_name\": \"server-v1.9.9\"\n" ;;
  *api.ipify.org*|*icanhazip.com*) echo 203.0.113.7 ;;
  *duckdns.org*) echo OK ;;
  *) printf ok ;;
esac'
stub sleep 'exit 0'
stub tailscale 'case "$1" in status) exit 0;; funnel) echo "https://box.tail1.ts.net/"; exit 0;; esac'
stub crontab 'case "$1" in -l) cat "$FF_CRON" 2>/dev/null || true;; -) cat > "$FF_CRON.n"; mv "$FF_CRON.n" "$FF_CRON";; esac'

export FF_LOG="$TMP/log" FF_CRON="$TMP/cron" PATH="$TMP/stubs:$PATH"
: > "$FF_LOG"
cd "$TMP/work"
run() { sh ./ff "$@" >"$TMP/out" 2>&1; }
getv() { sed -n "s/^$1=//p" .env | tail -n 1; }

# Rented, DuckDNS: the address and profile land in .env, and the Caddy profile is on.
cat > .env <<'E'
FF_PUBLIC_URL=https://example.invalid
E
FF_WHERE=2 FF_ADDR_CHOICE=2 FF_DUCK_NAME=mybox FF_DUCK_TOKEN=t FF_AUTO_BACKUP=n FF_SKIP_PUBLIC_CHECK=1 run setup || fail "rented setup failed"
[ "$(getv FF_PUBLIC_URL)" = https://mybox.duckdns.org ] || fail "wrong address: $(getv FF_PUBLIC_URL)"
[ "$(getv COMPOSE_PROFILES)" = https ] || fail "Caddy profile not on"
[ "$(getv FF_VERSION)" = 2.0.0 ] || fail "version not pinned"
[ "$(stat -c %a .env)" = 600 ] || fail ".env is not private"
grep -q 'Enrollment code' "$TMP/out" || grep -q 'admin codes add' "$FF_LOG" || fail "no code was made"
# A second run doesn't ask again.
FF_WHERE=2 run setup || fail "second setup failed"
grep -q 'already set up' "$TMP/out" || fail "second setup did not recognise the first"

# Home, Funnel: the address comes from Funnel, no Caddy profile.
rm -f .ff-setup-done .env; : > .env
FF_WHERE=1 FF_AUTO_BACKUP=n FF_SKIP_PUBLIC_CHECK=1 run setup || fail "home setup failed"
[ "$(getv FF_PUBLIC_URL)" = https://box.tail1.ts.net ] || fail "Funnel address not used: $(getv FF_PUBLIC_URL)"
[ -z "$(getv COMPOSE_PROFILES)" ] || fail "Caddy profile on for home"

# A bad answer stops cleanly.
rm -f .ff-setup-done; : > .env
if FF_WHERE=2 FF_ADDR_CHOICE=9 run setup; then fail "bad choice accepted"; fi
if FF_WHERE=2 FF_ADDR_CHOICE=2 FF_DUCK_NAME=x FF_DUCK_TOKEN=t FF_DEAD="https://www.duckdns.org/update?domains=x&token=t&ip=" run setup; then fail "dead DuckDNS accepted"; fi

# Update: newer is taken, a failing one is rolled back, current is left alone.
setenv_v() { printf 'FF_VERSION=%s\nFF_LOCAL_PORT=8080\nFF_PUBLIC_URL=https://a.example\n' "$1" > .env; }
setenv_v 2.0.0; FF_BACKUP_DIR="$TMP/bk" run update || fail "good update failed"
[ "$(getv FF_VERSION)" = 2.1.0 ] || fail "update did not move to 2.1.0"
setenv_v 2.0.0; if FF_BAD_UP=2.1.0 FF_BACKUP_DIR="$TMP/bk" run update; then fail "a failed update reported success"; fi
[ "$(getv FF_VERSION)" = 2.0.0 ] || fail "failed update was not rolled back"
setenv_v 2.1.0; run update || fail "no-op update failed"
grep -q 'Already on the newest' "$TMP/out" || fail "current version not recognised"
setenv_v 2.1.0; run update check; grep -q 'Up to date' "$TMP/out" || fail "check misreported"
setenv_v 2.0.0; run update check; grep -q 'Newer: 2.1.0' "$TMP/out" || fail "check missed a newer version"

# Cron lines: on, replaced not doubled, off.
run backup auto on; run backup auto on
[ "$(grep -c focusfence-backup "$FF_CRON")" = 1 ] || fail "backup line doubled"
run update auto on; grep -q focusfence-update "$FF_CRON" || fail "update line missing"
run backup auto off; ! grep -q focusfence-backup "$FF_CRON" || fail "backup line not removed"
grep -q focusfence-update "$FF_CRON" || fail "removing one removed the other"

# Doctor: a dead address and a missing backup are problems, and it says how to fix each.
setenv_v 2.1.0; printf 'FF_SETUP_PATH=home\n' >> .env
if FF_OFFLINE=1 FF_DEAD="https://a.example/healthz" FF_BACKUP_DIR="$TMP/none" run doctor; then fail "doctor passed a dead address"; fi
grep -q "doesn't answer" "$TMP/out" || fail "dead address not named"
grep -q 'No backup yet' "$TMP/out" || fail "missing backup not named"
grep -q 'tailscale funnel status' "$TMP/out" || fail "no fix for the home path"

# An unknown command is refused.
if run bogus; then fail "unknown command accepted"; fi

echo "test_ff: ok"
