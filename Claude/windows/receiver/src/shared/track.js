'use strict';

/**
 * Continuous-tracking presets and labels for the Desktop Location view,
 * shared with the tests. Mirrors the Kid's TrackPlan.DURATIONS_MIN.
 */

const DEFAULT_INTERVAL_SEC = 60;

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
    default: return '';
  }
}

function isActive(status) {
  return status === 'pending' || status === 'running';
}

module.exports = { DEFAULT_INTERVAL_SEC, PRESETS, durationLabel, trackStatusText, isActive };
