'use strict';

/**
 * Geo helpers for the Location view, shared with the tests.
 *   haversineMeters(a, b) - straight-line distance between {lat,lng} points.
 *   pathMeters(points)    - total length along an ordered list of points.
 *   formatDistance(m)     - "420 m" under 1 km, else "3.1 km".
 *   splitJourneys(points) - cuts an ordered list into journeys at long time gaps.
 */

// Two fixes more than this far apart in time belong to different journeys: the
// phone was not watched in between, so no line is drawn and no distance counted.
const JOURNEY_GAP_MS = 6 * 60 * 60 * 1000;

const R = 6371000; // Earth radius, metres

function toRad(d) { return (d * Math.PI) / 180; }

function haversineMeters(a, b) {
  if (!a || !b) return 0;
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const lat1 = toRad(a.lat);
  const lat2 = toRad(b.lat);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(h)));
}

function pathMeters(points) {
  let total = 0;
  for (let i = 1; i < points.length; i++) total += haversineMeters(points[i - 1], points[i]);
  return total;
}

function formatDistance(m) {
  if (!isFinite(m) || m < 0) return '';
  if (m < 1000) return Math.round(m) + ' m';
  return (m / 1000).toFixed(m < 10000 ? 1 : 0) + ' km';
}

/**
 * [{ lat, lng, t }] ordered oldest -> newest (t = epoch millis, may be missing)
 * -> [[...], [...]]: a new journey starts wherever the time gap to the previous
 * point exceeds maxGapMs. A point without a time stays in the current journey.
 */
function splitJourneys(points, maxGapMs) {
  const gap = Number.isFinite(maxGapMs) && maxGapMs > 0 ? maxGapMs : JOURNEY_GAP_MS;
  const journeys = [];
  let current = null;
  let lastT = null;
  for (const p of Array.isArray(points) ? points : []) {
    if (!p || typeof p.lat !== 'number' || typeof p.lng !== 'number') continue;
    const t = Number.isFinite(p.t) && p.t > 0 ? p.t : null;
    if (!current || (t !== null && lastT !== null && t - lastT > gap)) {
      current = [];
      journeys.push(current);
    }
    current.push(p);
    if (t !== null) lastT = t;
  }
  return journeys;
}

module.exports = { JOURNEY_GAP_MS, haversineMeters, pathMeters, formatDistance, splitJourneys };
