#!/bin/sh
# Checks install.sh's upgrade paths with stand-in systemctl and curl, under a temporary root. No root, no service.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
fail() { echo "test_install: $*" >&2; cat "$TMP/out" >&2 || true; exit 1; }

# A release folder to install from, and stand-ins for everything that would touch the machine.
mkdir -p "$TMP/release/bin" "$TMP/release/lib" "$TMP/stubs"
cp "$HERE/install.sh" "$TMP/release/"
printf '#!/bin/sh\n' > "$TMP/release/bin/focusfence-server"
chmod +x "$TMP/release/bin/focusfence-server"
echo new > "$TMP/release/VERSION"
stub() { printf '#!/bin/sh\n%s\n' "$2" > "$TMP/stubs/$1"; chmod +x "$TMP/stubs/$1"; }
stub id 'echo 0'
stub chown 'exit 0'
stub sleep 'exit 0'
stub java 'exit 0'
# The restart fails while the version file named in FF_BAD_RESTART is the live one.
stub systemctl '[ "$1" = restart ] && [ "$(cat "$FF_ROOT/opt/focusfence-server/VERSION")" = "${FF_BAD_RESTART:-}" ] && exit 1; exit 0'
stub curl 'case " ${FF_BAD_HEALTH:-} " in *" $(cat "$FF_ROOT/opt/focusfence-server/VERSION") "*) exit 22;; esac; printf ok'

setup() {
    rm -rf "$TMP/root"
    mkdir -p "$TMP/root/opt/focusfence-server" "$TMP/root/etc/focusfence-server" "$TMP/root/etc/systemd/system"
    echo old > "$TMP/root/opt/focusfence-server/VERSION"
    : > "$TMP/root/etc/systemd/system/focusfence-server.service"
}
run() { FF_ROOT="$TMP/root" PATH="$TMP/stubs:$PATH" sh "$TMP/release/install.sh" >"$TMP/out" 2>&1; }
live() { cat "$TMP/root/opt/focusfence-server/VERSION"; }

setup; run || fail "a good upgrade failed"
[ "$(live)" = new ] || fail "a good upgrade did not install"

setup; FF_BAD_RESTART=new; export FF_BAD_RESTART; if run; then fail "a failed restart reported success"; fi
[ "$(live)" = old ] || fail "a failed restart was not rolled back"
unset FF_BAD_RESTART

setup; FF_BAD_HEALTH=new; export FF_BAD_HEALTH; if run; then fail "a failed health check reported success"; fi
[ "$(live)" = old ] || fail "a failed health check was not rolled back"
unset FF_BAD_HEALTH

# The rollback itself is unhealthy: fail loudly, and the old copy is still the one in place.
setup; FF_BAD_HEALTH="new old"; export FF_BAD_HEALTH; if run; then fail "a failed rollback reported success"; fi
grep -q 'rollback also unhealthy' "$TMP/out" || fail "a failed rollback wasn't reported"
[ "$(live)" = old ] || fail "a failed rollback left the new version in place"
unset FF_BAD_HEALTH

# No curl or wget: refuse before touching anything. Only the tools the script needs up to that check are on PATH.
setup
mkdir -p "$TMP/bare"
for t in sh dirname cat sed tail tr; do ln -sf "$(command -v $t)" "$TMP/bare/$t"; done
cp "$TMP/stubs/id" "$TMP/stubs/systemctl" "$TMP/bare/"
if FF_ROOT="$TMP/root" PATH="$TMP/bare" sh "$TMP/release/install.sh" >"$TMP/out" 2>&1; then fail "installed without curl or wget"; fi
grep -q 'curl or wget' "$TMP/out" || fail "wrong reason without curl or wget"
[ "$(live)" = old ] || fail "changed something without curl or wget"

echo "test_install: ok"
