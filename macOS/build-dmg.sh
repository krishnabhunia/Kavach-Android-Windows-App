#!/bin/bash
# Kavach Desktop for macOS: sign the built app and pack it into the disk image.
#
# Usage: macOS/build-dmg.sh <Kavach Desktop.app> <out.dmg>
#
# Kavach Desktop is used on its owner's own Mac and is not handed out, so it is
# "ad-hoc" signed: a signature with no Apple Developer ID. Apple silicon runs no
# app without a valid signature, and packaging changes the app after Electron's
# own signature was made, so it is signed again here. macOS asks once, at the
# first open, for "Open Anyway" (macOS/README.md).
#
# With a Developer ID the pipeline does not use this script: electron-builder
# signs, notarises and makes the disk image itself (see the macos job).
set -euo pipefail

if [ "$#" -ne 2 ]; then
  echo "Usage: build-dmg.sh <Kavach Desktop.app> <out.dmg>" >&2
  exit 2
fi
APP="$1"; OUT="$2"
[ -d "$APP" ] || { echo "::error::app bundle '$APP' not found"; exit 1; }
[ "$(basename "$APP")" = "Kavach Desktop.app" ] || { echo "::error::the app must be named 'Kavach Desktop.app' (the updater looks for that name)"; exit 1; }

echo "==> Signing (ad-hoc): $APP"
codesign --force --deep --sign - "$APP"
# A bundle whose signature does not verify is refused by macOS ("damaged"), so this must not be skipped.
codesign --verify --deep --strict --verbose=2 "$APP"

STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
ditto "$APP" "$STAGE/Kavach Desktop.app"
ln -s /Applications "$STAGE/Applications"
cat > "$STAGE/If Kavach Desktop won't open.txt" <<'NOTE'
Kavach Desktop is not signed with an Apple Developer ID, so macOS blocks the
first open. This is needed once.

1. Drag "Kavach Desktop" onto "Applications".
2. Open Kavach Desktop from Applications. macOS says it cannot be opened: choose Done.
3. Open System Settings > Privacy & Security, scroll down, and choose "Open Anyway"
   beside "Kavach Desktop was blocked". Confirm with your password or Touch ID.

Later versions install themselves and should not ask again.
NOTE

rm -f "$OUT"
echo "==> Disk image: $OUT"
hdiutil create -volname "Kavach Desktop" -srcfolder "$STAGE" -fs HFS+ -format UDZO -ov "$OUT"
hdiutil verify "$OUT"
ls -la "$OUT"
