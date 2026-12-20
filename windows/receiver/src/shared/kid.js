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

module.exports = { REPORTS_VERSION_FROM, kidVersion, kidVersionText, kidSupports, trackHint };
