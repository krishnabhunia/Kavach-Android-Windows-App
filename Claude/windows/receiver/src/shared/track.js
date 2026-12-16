'use strict';

/**
 * Continuous-tracking presets and labels for the Desktop Location view,
 * shared with the tests. Mirrors the Kid's TrackPlan.DURATIONS_MIN.
 */

const DEFAULT_INTERVAL_SEC = 60;

// A request the phone has not answered is dead once its own duration plus this
// grace has passed (15 min = how often Kavach Kid polls in No-notification
// mode). Mirrors the Kid's TrackPlan.PENDING_GRACE_MIN.
const PENDING_GRACE_MIN = 15;
// After this long without an answer the parent is told what tracking needs.
const PENDING_HINT_AFTER_MS = 60_000;
// The first Kavach Kid that answers "track" requests.
const MIN_KID_VERSION = '1.19.0';

const PRESETS = [
  { min: 15, label: '15 min' },
  { min: 60, label: '1 hour' },
  { min: 120, label: '2 hours' },
  { min: 480, label: '8 hours' },
  { min: 1440, label: '24 hours' }
];

function durationLabel(min) {
  const p = PRESETS.find((x) => x.min === min);
  if (p) return p.label;
  if (min % 60 === 0) return (min / 60) + ' h';
  return min + ' min';
}

// Human status line for an active/finished track command document.
function trackStatusText(status, durationMin, points) {
  const n = points || 0;
  const dur = durationLabel(durationMin);
  switch (status) {
    case 'pending': return 'Starting tracking (' + dur + ')…';
    case 'running': return 'Tracking for ' + dur + ' · ' + n + (n === 1 ? ' point' : ' points');
    case 'done': return 'Tracking finished · ' + n + (n === 1 ? ' point' : ' points');
    case 'stopped': return 'Tracking stopped · ' + n + (n === 1 ? ' point' : ' points');
    case 'superseded': return 'Replaced by a newer tracking request';
    case 'stop': return 'Stop sent · waiting for the phone';
    case 'expired': return 'Tracking request expired · the phone did not answer';
    default: return '';
  }
}

function isActive(status) {
  return status === 'pending' || status === 'running';
}

/** Epoch millis after which an unanswered request is dead. */
function pendingExpiresAt(requestedAtMs, durationMin) {
  const dur = Number.isFinite(durationMin) && durationMin > 0 ? durationMin : 60;
  return requestedAtMs + (dur + PENDING_GRACE_MIN) * 60_000;
}

/** True only for a pending request whose time has passed; unknown times never expire. */
function isPendingExpired(status, requestedAtMs, durationMin, now) {
  if (status !== 'pending') return false;
  if (!Number.isFinite(requestedAtMs) || requestedAtMs <= 0 || !Number.isFinite(now)) return false;
  return now >= pendingExpiresAt(requestedAtMs, durationMin);
}

/**
 * The status to SHOW for a command whose stored status is [serverStatus]: a
 * pending request past its time reads as "expired". This is only a view - the
 * caller keeps listening, so a late "running" from the phone (or from a PC that
 * was offline and held a stale "pending") still replaces it.
 */
function effectiveStatus(serverStatus, requestedAtMs, durationMin, now) {
  return isPendingExpired(serverStatus, requestedAtMs, durationMin, now) ? 'expired' : (serverStatus || null);
}

/** True once a pending request has waited long enough to explain why. */
function needsPendingHint(status, requestedAtMs, now) {
  return status === 'pending' && Number.isFinite(requestedAtMs) && requestedAtMs > 0 &&
    Number.isFinite(now) && now - requestedAtMs > PENDING_HINT_AFTER_MS;
}

module.exports = {
  DEFAULT_INTERVAL_SEC, PENDING_GRACE_MIN, PENDING_HINT_AFTER_MS, MIN_KID_VERSION, PRESETS,
  durationLabel, trackStatusText, isActive, pendingExpiresAt, isPendingExpired, effectiveStatus, needsPendingHint
};
