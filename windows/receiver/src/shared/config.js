'use strict';

/**
 * Parses the Firebase web-app config the parent pastes on first run.
 *
 * Accepts either plain JSON or the JavaScript snippet the Firebase console shows
 * (`const firebaseConfig = { apiKey: "...", ... };`). Only the known keys are
 * kept. The web config is not a secret (access is enforced by Firestore rules),
 * but it is kept out of git so the repo never carries one project's settings.
 */

const KNOWN_KEYS = [
  'apiKey',
  'authDomain',
  'projectId',
  'storageBucket',
  'messagingSenderId',
  'appId',
  'measurementId'
];
const REQUIRED_KEYS = ['apiKey', 'authDomain', 'projectId', 'appId'];

function toJsonText(text) {
  const start = text.indexOf('{');
  const end = text.lastIndexOf('}');
  if (start < 0 || end <= start) return null;
  const body = text.slice(start, end + 1);
  try {
    JSON.parse(body);
    return body;
  } catch (_) {
    // JavaScript object literal -> JSON: quote bare keys, single -> double
    // quotes, drop trailing commas and // comments.
    return body
      .replace(/\/\/[^\n]*/g, '')
      .replace(/'/g, '"')
      .replace(/([{,]\s*)([A-Za-z_][A-Za-z0-9_]*)\s*:/g, '$1"$2":')
      .replace(/,\s*}/g, '}');
  }
}

function parseFirebaseConfig(text) {
  if (typeof text !== 'string' || text.trim() === '') {
    return { ok: false, error: 'Paste the Firebase web config first.' };
  }
  const json = toJsonText(text);
  if (json === null) {
    return { ok: false, error: 'No { ... } block found. Copy the whole firebaseConfig object.' };
  }
  let raw;
  try {
    raw = JSON.parse(json);
  } catch (e) {
    return { ok: false, error: 'Could not read the config: ' + e.message };
  }
  if (raw === null || typeof raw !== 'object' || Array.isArray(raw)) {
    return { ok: false, error: 'The config must be an object.' };
  }
  const config = {};
  for (const key of KNOWN_KEYS) {
    if (typeof raw[key] === 'string' && raw[key].trim() !== '') config[key] = raw[key].trim();
  }
  const missing = REQUIRED_KEYS.filter((k) => !config[k]);
  if (missing.length > 0) {
    return { ok: false, error: 'Missing: ' + missing.join(', ') + '.' };
  }
  if (/placeholder|dummy/i.test(config.apiKey) || /placeholder/i.test(config.projectId)) {
    return { ok: false, error: 'This is the placeholder config, not your project\'s.' };
  }
  return { ok: true, config };
}

module.exports = { parseFirebaseConfig, KNOWN_KEYS, REQUIRED_KEYS };
