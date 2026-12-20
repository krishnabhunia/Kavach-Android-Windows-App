'use strict';

/** Pure formatting + pairing helpers shared by the renderer and the tests. */

const PAIRING_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
const PAIRING_LENGTH = 6;

/**
 * 6-character pairing code without look-alikes (0/O, 1/I/L). randomInt(n)
 * must return an integer in [0, n); the renderer passes a crypto-backed one.
 */
function generatePairingCode(randomInt) {
  let code = '';
  for (let i = 0; i < PAIRING_LENGTH; i++) {
    code += PAIRING_ALPHABET[randomInt(PAIRING_ALPHABET.length)];
  }
  return code;
}

function isValidPairingCode(code) {
  return typeof code === 'string' &&
    code.length === PAIRING_LENGTH &&
    [...code].every((c) => PAIRING_ALPHABET.includes(c));
}

function smsDirection(type) {
  if (type === 'in') return 'Received from';
  if (type === 'out') return 'Sent to';
  return 'SMS (' + (type || 'unknown') + ')';
}

const CALL_LABELS = {
  in: 'Incoming',
  out: 'Outgoing',
  missed: 'Missed',
  voicemail: 'Voicemail',
  rejected: 'Rejected',
  blocked: 'Blocked'
};

function callLabel(type) {
  return CALL_LABELS[type] || 'Call';
}

function counterpart(numberOrAddress) {
  const s = (numberOrAddress || '').trim();
  return s === '' ? 'Unknown number' : s;
}

/** 65 -> "1m 05s", 42 -> "42s", 0 / missing -> "—". */
function callDuration(seconds) {
  const s = Number(seconds);
  if (!Number.isFinite(s) || s <= 0) return '—';
  const m = Math.floor(s / 60);
  const r = Math.floor(s % 60);
  return m > 0 ? m + 'm ' + String(r).padStart(2, '0') + 's' : r + 's';
}

/** "11 Dec, 14:05"; "Just now" while the server timestamp is pending. */
function formatTime(ms, timeZone) {
  if (ms === null || ms === undefined) return 'Just now';
  const opts = { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false };
  if (timeZone) opts.timeZone = timeZone;
  return new Intl.DateTimeFormat('en-GB', opts).format(new Date(ms));
}

/** "just now", "5 min ago", "3 h ago", "2 d ago". */
function ago(ms, now) {
  if (ms === null || ms === undefined) return 'never';
  const sec = Math.max(0, Math.floor((now - ms) / 1000));
  if (sec < 60) return 'just now';
  const min = Math.floor(sec / 60);
  if (min < 60) return min + ' min ago';
  const h = Math.floor(min / 60);
  if (h < 48) return h + ' h ago';
  return Math.floor(h / 24) + ' d ago';
}

function batteryText(battery) {
  if (!battery || typeof battery.level !== 'number') return 'Battery: unknown';
  return 'Battery: ' + battery.level + '%' + (battery.charging ? ' · charging' : '');
}

/** Locate command status as the parent sees it. */
const LOCATE_FAILURES = {
  no_permission: 'location permission is off in Kavach Kid',
  location_off: 'location is turned off on the phone',
  no_fix: 'no GPS fix within 30 seconds',
  expired: 'the request was over an hour old when the phone saw it',
  write_failed: 'the phone could not upload the location'
};

function locateStatus(status, reason) {
  if (status === 'done') return 'Location received.';
  if (status === 'pending') return 'Waiting for the phone to answer…';
  if (status === 'failed') {
    const why = LOCATE_FAILURES[reason];
    return 'The phone could not get a location' + (why ? ': ' + why + '.' : '.');
  }
  return '';
}

/**
 * Conversation key for an SMS address, so one contact's messages group into one
 * thread however the phone wrote the number:
 *  - phone numbers -> last 10 digits ("+91 98000 00000" == "09800000000")
 *  - Indian sender IDs drop the operator prefix and suffix ("VM-HDFCBK-S" == "AX-HDFCBK")
 *  - anything else -> lower-cased, spaces removed; blank -> "unknown"
 */
function threadKey(address) {
  const a = (address || '').trim();
  if (a === '') return 'unknown';
  if (/^[+\d\s\-().]+$/.test(a) && /\d/.test(a)) {
    const digits = a.replace(/\D/g, '');
    return 'n:' + (digits.length > 10 ? digits.slice(-10) : digits);
  }
  const id = a.toUpperCase().replace(/^[A-Z]{2}-/, '').replace(/-[A-Z]$/, '');
  return 's:' + id.toLowerCase().replace(/\s+/g, '');
}

/**
 * Groups SMS ({ id, address, body, type, ts }) into conversations.
 * Returns threads newest first; each has { key, address, count, lastTs, last,
 * messages } with messages oldest first (chat order). ts null = pending, i.e. newest.
 */
function groupThreads(messages) {
  const sortTs = (m) => (m.ts === null || m.ts === undefined ? Number.POSITIVE_INFINITY : m.ts);
  const byKey = new Map();
  for (const m of messages || []) {
    const key = threadKey(m.address);
    if (!byKey.has(key)) byKey.set(key, []);
    byKey.get(key).push(m);
  }
  const threads = [];
  for (const [key, list] of byKey) {
    list.sort((a, b) => sortTs(a) - sortTs(b) || String(a.id).localeCompare(String(b.id)));
    const last = list[list.length - 1];
    threads.push({ key, address: counterpart(last.address), count: list.length, lastTs: last.ts ?? null, last, messages: list });
  }
  threads.sort((a, b) => sortTs(b.last) - sortTs(a.last) || a.key.localeCompare(b.key));
  return threads;
}

/** One-line preview of a thread's last message, prefixed "You: " when the child sent it. */
function threadSnippet(last, max = 60) {
  const body = String((last && last.body) || '').replace(/\s+/g, ' ').trim();
  const cut = body.length > max ? body.slice(0, max - 1) + '…' : body;
  return (last && last.type === 'out' ? 'Sent: ' : '') + cut;
}

module.exports = {
  threadKey,
  groupThreads,
  threadSnippet,
  PAIRING_ALPHABET,
  PAIRING_LENGTH,
  generatePairingCode,
  isValidPairingCode,
  smsDirection,
  callLabel,
  counterpart,
  callDuration,
  formatTime,
  ago,
  batteryText,
  locateStatus
};
