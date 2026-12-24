'use strict';

/**
 * Geo helpers for the Location view, shared with the tests.
 *   haversineMeters(a, b) - straight-line distance between {lat,lng} points.
 *   pathMeters(points)    - total length along an ordered list of points.
 *   formatDistance(m)     - "420 m" under 1 km, else "3.1 km".
 *   splitJourneys(points) - cuts an ordered list into journeys at long time gaps.
 *   arcPoints(a, b)       - a gentle curve from a to b, for the Locate now jump.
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

/**
 * Points along a gentle arc from a to b (both {lat,lng}), bent sideways by
 * [bend] x the straight distance, for the Locate now jump. The bend makes the
 * jump read as "as the crow flies", not as a road the phone followed.
 * Works in a local flat frame (longitude scaled by cos(latitude)), which is
 * exact enough for the few kilometres a jump usually spans. Returns [] for bad
 * input and [a, b] when the two points are the same.
 */
function arcPoints(a, b, steps, bend) {
  const ok = (p) => p && Number.isFinite(p.lat) && Number.isFinite(p.lng);
  if (!ok(a) || !ok(b)) return [];
  const n = Number.isInteger(steps) && steps >= 2 ? steps : 24;
  const k = Number.isFinite(bend) ? bend : 0.22;
  const kx = Math.cos(toRad((a.lat + b.lat) / 2)) || 1e-9;
  const ax = a.lng * kx, ay = a.lat, bx = b.lng * kx, by = b.lat;
  const dx = bx - ax, dy = by - ay;
  if (dx === 0 && dy === 0) return [{ lat: a.lat, lng: a.lng }, { lat: b.lat, lng: b.lng }];
  // Control point: the midpoint pushed sideways (to the left of a -> b).
  const cx = (ax + bx) / 2 - dy * k, cy = (ay + by) / 2 + dx * k;
  const out = [];
  for (let i = 0; i <= n; i++) {
    const t = i / n, u = 1 - t;
    const x = u * u * ax + 2 * u * t * cx + t * t * bx;
    const y = u * u * ay + 2 * u * t * cy + t * t * by;
    out.push({ lat: y, lng: x / kx });
  }
  return out;
}

module.exports = { JOURNEY_GAP_MS, haversineMeters, pathMeters, formatDistance, splitJourneys, arcPoints };
