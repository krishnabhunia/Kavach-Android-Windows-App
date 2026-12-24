'use strict';

/**
 * Kavach Desktop on the Mac: pure helpers (unit-tested). The Mac app is the
 * same code as the Windows app; only what macOS does differently lives here:
 * where the app sits, how it replaces itself with a new version, and how it
 * opens at login.
 */

const APP_BUNDLE_NAME = 'Kavach Desktop.app';
const LOGIN_LABEL = 'com.krishna.kavach.desktop.login';

/**
 * "/Applications/Kavach Desktop.app" from the running program's path
 * (".../Kavach Desktop.app/Contents/MacOS/Kavach Desktop"); null when the
 * program is not inside an app bundle (a development run).
 */
function bundlePath(execPath) {
  const m = /^(\/.*?\.app)\/Contents\/MacOS\/[^/]+$/.exec(String(execPath || ''));
  return m ? m[1] : null;
}

/**
 * Can the app replace itself where it sits? Not when it runs from the disk
 * image, not from the read-only copy macOS makes of an app that was never
 * moved out of Downloads (App Translocation), and not when it was renamed:
 * the new version is looked up in the disk image by its own name.
 */
function canReplaceAt(bundle) {
  if (typeof bundle !== 'string' || !bundle.startsWith('/')) return false;
  if (!bundle.endsWith('/' + APP_BUNDLE_NAME)) return false;
  if (bundle.startsWith('/Volumes/') || bundle.includes('/AppTranslocation/')) return false;
  return !/[\r\n]/.test(bundle);
}

function xml(text) {
  return String(text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&apos;');
}

/** ~/Library/LaunchAgents/<label>.plist: macOS runs it when the user logs in. */
function loginAgentFile(home) {
  return String(home).replace(/\/+$/, '') + '/Library/LaunchAgents/' + LOGIN_LABEL + '.plist';
}

/**
 * "Open Kavach Desktop at login": a per-user launch agent that opens the app
 * hidden (in the menu bar). A launch agent is used instead of a login item
 * because it can pass --hidden, and because it works for an app that is not
 * signed with a Developer ID.
 */
function loginAgentPlist(bundle) {
  const args = ['/usr/bin/open', '-a', bundle, '--args', '--hidden'];
  return [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">',
    '<plist version="1.0">',
    '<dict>',
    '  <key>Label</key>',
    '  <string>' + LOGIN_LABEL + '</string>',
    '  <key>ProgramArguments</key>',
    '  <array>',
    ...args.map((a) => '    <string>' + xml(a) + '</string>'),
    '  </array>',
    '  <key>RunAtLoad</key>',
    '  <true/>',
    '</dict>',
    '</plist>',
    ''
  ].join('\n');
}

/**
 * The shell script that replaces the app with the one inside a downloaded
 * disk image. The app starts it just before it closes:
 *   sh <script> <pid to wait for> <disk image> <app bundle> <hidden|shown> <log file>
 * Every path arrives as an argument, never inside the script text, so a path
 * with spaces or quotes cannot change what runs. If any step fails, the old
 * app is left (or put back) in place and opened again, so alerts keep coming.
 */
const UPDATE_SCRIPT = [
  '#!/bin/sh',
  '# Kavach Desktop: replace the app with the one inside a downloaded disk image.',
  'PID="$1"; DMG="$2"; APP="$3"; MODE="$4"; LOG="$5"',
  'if [ -n "$LOG" ]; then exec >>"$LOG" 2>&1; fi',
  'echo "--- $(date "+%Y-%m-%d %H:%M:%S") update from $DMG"',
  'NEW="$APP.kavach-new"; OLD="$APP.kavach-old"; MNT=""',
  'reopen() {',
  '  if [ "$MODE" = "hidden" ]; then /usr/bin/open "$APP" --args --hidden; else /usr/bin/open "$APP"; fi',
  '}',
  'fail() {',
  '  echo "FAILED: $1"',
  '  if [ -n "$MNT" ]; then /usr/bin/hdiutil detach "$MNT" -quiet -force; rmdir "$MNT" 2>/dev/null; fi',
  '  rm -rf "$NEW"',
  '  if [ ! -d "$APP" ] && [ -d "$OLD" ]; then mv "$OLD" "$APP"; fi',
  '  reopen',
  '  exit 1',
  '}',
  'case "$APP" in',
  '  /*"/' + APP_BUNDLE_NAME + '") ;;',
  '  *) echo "FAILED: not the Kavach Desktop app: $APP"; exit 1 ;;',
  'esac',
  '# 1. wait, at most 30 seconds, until the running app has closed',
  'i=0',
  'while kill -0 "$PID" 2>/dev/null; do',
  '  i=$((i + 1))',
  '  if [ "$i" -gt 150 ]; then fail "Kavach Desktop did not close"; fi',
  '  sleep 0.2',
  'done',
  '# 2. copy the new app out of the disk image, next to the old one',
  '[ -f "$DMG" ] || fail "the download is missing"',
  'MNT="$(/usr/bin/mktemp -d "${TMPDIR:-/tmp}/kavach-update.XXXXXX")" || { MNT=""; fail "no temporary folder"; }',
  'if ! /usr/bin/hdiutil attach -nobrowse -readonly -noautoopen -mountpoint "$MNT" "$DMG"; then',
  '  rmdir "$MNT" 2>/dev/null; MNT=""',
  '  fail "the disk image did not open"',
  'fi',
  '[ -d "$MNT/' + APP_BUNDLE_NAME + '" ] || fail "the disk image holds no ' + APP_BUNDLE_NAME + '"',
  'rm -rf "$NEW" "$OLD"',
  '/usr/bin/ditto "$MNT/' + APP_BUNDLE_NAME + '" "$NEW" || fail "the new app could not be copied"',
  '/usr/bin/hdiutil detach "$MNT" -quiet || /usr/bin/hdiutil detach "$MNT" -quiet -force',
  'rmdir "$MNT" 2>/dev/null; MNT=""',
  '# 3. a new app whose signature does not verify would not open: keep the old one',
  '/usr/bin/codesign --verify --deep --strict "$NEW" || fail "the signature of the new app is not valid"',
  '# 4. swap, then open the new app',
  'mv "$APP" "$OLD" || fail "the old app could not be moved aside"',
  'mv "$NEW" "$APP" || fail "the new app could not be put in place"',
  'rm -rf "$OLD"',
  'echo "updated"',
  'reopen',
  ''
].join('\n');

/** The arguments for UPDATE_SCRIPT, after the script's own path. */
function updateArgs(pid, dmg, bundle, hidden, logFile) {
  return [String(pid), String(dmg), String(bundle), hidden ? 'hidden' : 'shown', String(logFile || '')];
}

/** "macOS 15.2 (arm64)" for the feedback mail, instead of the kernel name "Darwin". */
function systemLabel(systemVersion, arch) {
  const v = typeof systemVersion === 'string' ? systemVersion.trim() : '';
  return 'macOS' + (v ? ' ' + v : '') + ' (' + String(arch || 'unknown') + ')';
}

module.exports = {
  APP_BUNDLE_NAME, LOGIN_LABEL, UPDATE_SCRIPT,
  bundlePath, canReplaceAt, loginAgentFile, loginAgentPlist, updateArgs, systemLabel
};
