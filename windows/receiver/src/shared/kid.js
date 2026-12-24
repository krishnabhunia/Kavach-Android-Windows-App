'use strict';

/**
 * What the parent app can say about the Kavach Kid on a phone (pure, unit-tested).
 * Kavach Kid reports its own version as devices/{childId}.appVersion from 1.20.0;
 * an older Kid reports nothing, which is itself useful to know.
 */
const { parseVersion, compareVersions } = require('./update.js');

/** The first Kavach Kid that reports its version. */
const REPORTS_VERSION_FROM = '1.20.0';

/** "1.20.0" when the device record carries a valid version, else null. */
function kidVersion(device) {
  const v = device && typeof device.appVersion === 'string' ? device.appVersion.trim() : '';
  return parseVersion(v) ? v : null;
}

/** Short label for the toolbar and the Children & devices list. */
function kidVersionText(device) {
  const v = kidVersion(device);
  return v ? 'Kavach Kid ' + v : 'Kavach Kid older than ' + REPORTS_VERSION_FROM;
}

/** true / false when known, null when the Kid is too old to say. */
function kidSupports(device, minVersion) {
  const v = kidVersion(device);
  if (!v) return null;
  return compareVersions(v, minVersion) >= 0;
}

/** Why a tracking request may be going unanswered, given what is known of the Kid. */
function trackHint(device, minVersion) {
  const ok = kidSupports(device, minVersion);
  if (ok === false) {
    return 'No answer: this phone has Kavach Kid ' + kidVersion(device) + ', tracking needs ' + minVersion + ' or later. Update Kavach Kid on the phone.';
  }
  if (ok === null) {
    return 'No answer yet. Tracking needs Kavach Kid ' + minVersion + ' or later, online, with Location allowed. This phone\'s Kavach Kid does not report its version (older than ' + REPORTS_VERSION_FROM + '): update Kavach Kid on the phone to be sure.';
  }
  return 'No answer yet. The phone must be online with Location allowed; in No-notification mode Kavach Kid answers within 15 minutes.';
}

// ---------- The exact build (Kavach Kid 1.23.0+ also sends appBuild, appChannel, appVersionCode, appBuiltOn, appUpdatedAt) ----------

const BUILD = /^[0-9A-Za-z.\-]{1,40}$/;

/** true when the Kid says it is a beta (pull-request) build. */
function kidIsBeta(device) {
  if (!device) return false;
  return device.appChannel === 'beta' || (typeof device.appBuild === 'string' && /-beta/i.test(device.appBuild));
}

/**
 * The version line and its status:
 * { text: 'Kavach Kid 1.23.0 · Release', status: 'up to date' | 'behind 1.24.0' | '', kind: 'ok' | 'behind' | 'beta' | '' }.
 * [newest] is the newest full release this app knows of. An older Kid keeps kidVersionText's wording.
 */
function kidLine(device, newest) {
  const v = kidVersion(device);
  if (!v) return { text: kidVersionText(device), status: '', kind: '' };
  const beta = kidIsBeta(device);
  const build = typeof device.appBuild === 'string' ? device.appBuild.trim() : '';
  const shown = beta && BUILD.test(build) && build.startsWith(v) ? build : v;
  const text = 'Kavach Kid ' + shown + ' · ' + (beta ? 'Beta' : 'Release');
  if (beta) return { text, status: '', kind: 'beta' };
  if (!parseVersion(newest)) return { text, status: '', kind: '' };
  return compareVersions(v, newest) >= 0
    ? { text, status: 'up to date', kind: 'ok' }
    : { text, status: 'behind ' + String(newest).trim(), kind: 'behind' };
}

/** "Build 1023000 · built 24-Dec-2026 · updated itself on 24-Dec-2026, 03:12" - only the parts the Kid sent. */
function kidDetail(device, updatedOn) {
  if (!device) return '';
  const parts = [];
  const code = Number(device.appVersionCode);
  if (Number.isInteger(code) && code > 0) parts.push('Build ' + code);
  const built = typeof device.appBuiltOn === 'string' ? device.appBuiltOn.trim() : '';
  if (built && built.length <= 20) parts.push('built ' + built);
  if (typeof updatedOn === 'string' && updatedOn) parts.push('updated itself on ' + updatedOn);
  return parts.join(' · ');
}

/** 24-Dec-2026, 03:12 in the PC's own time zone ('' for no time). */
function stamp(ms) {
  if (typeof ms !== 'number' || !Number.isFinite(ms) || ms <= 0) return '';
  const d = new Date(ms);
  const two = (n) => String(n).padStart(2, '0');
  const mon = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'][d.getMonth()];
  return two(d.getDate()) + '-' + mon + '-' + d.getFullYear() + ', ' + two(d.getHours()) + ':' + two(d.getMinutes());
}

module.exports = { REPORTS_VERSION_FROM, kidVersion, kidVersionText, kidSupports, trackHint, kidIsBeta, kidLine, kidDetail, stamp };
