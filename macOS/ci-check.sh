#!/bin/bash
# Kavach Desktop for macOS: proves on a real Mac (the macOS runner) what the
# unit tests cannot.
#   1. The disk image holds "Kavach Desktop.app" for Apple silicon, at the
#      expected version, with a signature that verifies.
#   2. The app's own update script replaces an installed copy with the app
#      from the disk image.
#   3. The replaced app opens and stays open.
#   4. A broken download leaves the installed app where it was.
#
# Usage: macOS/ci-check.sh <KavachDesktop_x.y.z.dmg> <x.y.z>
set -euo pipefail

if [ "$#" -ne 2 ]; then
  echo "Usage: ci-check.sh <disk image> <expected version>" >&2
  exit 2
fi
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DMG="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
VER="$2"
NAME="Kavach Desktop.app"
WORK="$(mktemp -d)"
APPS="$WORK/Applications"
APP="$APPS/$NAME"
BIN="$APP/Contents/MacOS/Kavach Desktop"
MARK="$APP/Contents/Resources/old-install-marker"
LOG="$WORK/update.log"
MNT="$WORK/mnt"

running() { pgrep -f "$NAME/Contents/MacOS/Kavach Desktop" >/dev/null 2>&1; }
stop_app() {
  pkill -f "$NAME/Contents/MacOS/Kavach Desktop" >/dev/null 2>&1 || true
  for _ in $(seq 1 20); do running || return 0; sleep 0.5; done
  pkill -9 -f "$NAME/Contents/MacOS/Kavach Desktop" >/dev/null 2>&1 || true
}
cleanup() {
  stop_app
  hdiutil detach "$MNT" -quiet -force >/dev/null 2>&1 || true
  rm -rf "$WORK"
}
trap cleanup EXIT

mkdir -p "$APPS" "$MNT"

echo "==> 1. What the disk image holds"
hdiutil attach -nobrowse -readonly -noautoopen -mountpoint "$MNT" "$DMG"
ls -la "$MNT"
test -d "$MNT/$NAME" || { echo "::error::the disk image holds no $NAME"; exit 1; }
test -L "$MNT/Applications" || { echo "::error::the disk image has no Applications shortcut to drag onto"; exit 1; }
codesign --verify --deep --strict --verbose=2 "$MNT/$NAME"
codesign -dvv "$MNT/$NAME" 2>&1 | grep -E '^(Identifier|Authority|TeamIdentifier|Signature|Runtime)' || true
GOT="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$MNT/$NAME/Contents/Info.plist")"
[ "$GOT" = "$VER" ] || { echo "::error::the app says version '$GOT', expected '$VER'"; exit 1; }
ARCHS="$(lipo -archs "$MNT/$NAME/Contents/MacOS/Kavach Desktop")"
[ "$ARCHS" = "arm64" ] || { echo "::error::the app is built for '$ARCHS', expected arm64 (Apple silicon)"; exit 1; }
ditto "$MNT/$NAME" "$APP"                      # the "installed" copy the update will replace
hdiutil detach "$MNT" -quiet
echo "Disk image: $NAME $GOT, $ARCHS, signature verifies."

echo "==> 2. The app's own update script replaces the installed copy"
touch "$MARK"                                  # only the old copy has this file
node -e 'process.stdout.write(require(process.argv[1]).UPDATE_SCRIPT)' "$ROOT/windows/receiver/src/shared/mac.js" > "$WORK/mac-update.sh"
sh -n "$WORK/mac-update.sh"
# 999999 is no process, so the script does not wait for an app to close.
if ! sh "$WORK/mac-update.sh" 999999 "$DMG" "$APP" hidden "$LOG"; then
  cat "$LOG" || true
  echo "::error::the update script failed"; exit 1
fi
cat "$LOG"
test ! -e "$MARK" || { echo "::error::the old app is still in place after the update"; exit 1; }
test ! -e "$APP.kavach-old" || { echo "::error::the old app was left behind"; exit 1; }
test ! -e "$APP.kavach-new" || { echo "::error::a half-installed app was left behind"; exit 1; }
codesign --verify --deep --strict "$APP"
echo "The installed copy was replaced and its signature verifies."

echo "==> 3. The replaced app opens and stays open"
for _ in $(seq 1 40); do running && break; sleep 1; done
if ! running; then
  echo "::error::Kavach Desktop did not start after the update"
  echo "--- starting it directly to show why ---"
  ( ELECTRON_ENABLE_LOGGING=1 "$BIN" --hidden & PID=$!; sleep 15; kill "$PID" 2>/dev/null || true ) 2>&1 | tail -60 || true
  ls -t "$HOME/Library/Logs/DiagnosticReports" 2>/dev/null | head -5 || true
  exit 1
fi
sleep 10
running || { echo "::error::Kavach Desktop started and closed again within 10 seconds"; ls -t "$HOME/Library/Logs/DiagnosticReports" 2>/dev/null | head -5 || true; exit 1; }
echo "Kavach Desktop is running 10 seconds after the update."
stop_app

echo "==> 4. A broken download leaves the installed app in place"
printf 'this is not a disk image' > "$WORK/bad.dmg"
touch "$MARK"
if sh "$WORK/mac-update.sh" 999999 "$WORK/bad.dmg" "$APP" hidden "$LOG"; then
  echo "::error::the update script accepted a broken download"; exit 1
fi
tail -5 "$LOG"
test -e "$MARK" || { echo "::error::a broken download removed the installed app"; exit 1; }
test -x "$BIN" || { echo "::error::the installed app is no longer complete"; exit 1; }
test ! -e "$APP.kavach-new" || { echo "::error::a half-installed app was left behind"; exit 1; }
echo "The installed app is untouched after a broken download."
echo "All Mac checks passed."
