'use strict';

/**
 * What the Location map draws (design KL-r1, approved Q1-Q6), as pure data so
 * the tests can check it. The renderer turns the model into Leaflet layers.
 *
 *   mode 'track' - the latest fix belongs to the tracking session (or arrived
 *                  while it runs): every point of that session is joined,
 *                  Start -> Stop, by a solid line (Q1). A Locate now answered
 *                  during tracking is just one more point (Q3).
 *   mode 'spot'  - the latest fix is a Locate now: ONE jump from the last ping
 *                  to it, nothing else joined. A newer Locate now replaces it.
 *   mode 'plain' - the latest fix is from a tracking session this PC is no
 *                  longer showing (after a child switch, Q2): pins only.
 *   mode 'none'  - no usable fix.
 * Older fixes are always grey pins and are never joined (Q6).
 */

const { haversineMeters, pathMeters, formatDistance, splitJourneys } = require('./geo.js');
const { formatTime } = require('./format.js');

function validFix(f) {
  return !!f && typeof f.lat === 'number' && typeof f.lng === 'number' &&
    Number.isFinite(f.lat) && Number.isFinite(f.lng) && Math.abs(f.lat) <= 90 && Math.abs(f.lng) <= 180;
}

function hasTime(f) {
  return Number.isFinite(f.t) && f.t > 0;
}

function keyOf(f) {
  return f.id != null ? String(f.id) : f.lat + ',' + f.lng + ',' + f.t;
}

// Oldest first; a fix without a time sorts last (it was just written).
function byTime(a, b) {
  const ta = hasTime(a) ? a.t : Infinity;
  const tb = hasTime(b) ? b.t : Infinity;
  return ta === tb ? 0 : ta < tb ? -1 : 1;
}

function emptyModel() {
  return { mode: 'none', latest: null, active: false, trail: [], start: null, end: null, segment: null, pins: [], joined: [] };
}

/**
 * fixes   - the map feed, newest first: [{ id, lat, lng, t, accuracy, cmdId, track }].
 * session - the tracking session this PC shows, or null:
 *           { cmdId, active, points: [fix, ...] } (points in any order; read by
 *           their own query, so a long session is not capped by the feed, plus
 *           the Locate now fixes that joined it while it ran - see [joined]).
 * A 'track' model also lists [joined]: the fixes it added from the feed that
 * carry another cmdId (Locate now during tracking, Q3). The caller keeps them
 * and passes them back in session.points, so they stay on the trail after they
 * leave the 20-fix feed and after tracking stops.
 */
function buildMapModel(fixes, session) {
  const list = (Array.isArray(fixes) ? fixes : []).filter(validFix);
  if (list.length === 0) return emptyModel();
  const latest = list[0];
  const sid = session && session.cmdId ? session.cmdId : null;
  const active = !!(session && session.active);

  if (sid) {
    const byId = new Map();
    (Array.isArray(session.points) ? session.points : []).filter(validFix).forEach((p) => byId.set(keyOf(p), p));
    list.forEach((f) => { if (f.cmdId === sid) byId.set(keyOf(f), f); });
    const timed = [...byId.values()].filter(hasTime);
    const startT = timed.length ? Math.min(...timed.map((p) => p.t)) : null;
    // Membership is by id, not only cmdId: a Locate now that joined the running
    // trail (handed back in session.points) still belongs to it after Stop.
    const inSession = latest.cmdId === sid || byId.has(keyOf(latest));
    // Q3: while tracking runs, a Locate now answered after the first tracked
    // point joins the trail instead of drawing its own jump.
    const joinsRunning = active && startT !== null && (!hasTime(latest) || latest.t >= startT);
    if (inSession || joinsRunning) {
      const joined = [];
      if (active && startT !== null) {
        list.forEach((f) => {
          if (f.cmdId !== sid && f.track !== true && (!hasTime(f) || f.t >= startT) && !byId.has(keyOf(f))) {
            byId.set(keyOf(f), f);
            joined.push(f);
          }
        });
      }
      const points = [...byId.values()].sort(byTime);
      const used = new Set(points.map(keyOf));
      return {
        mode: 'track',
        latest: points[points.length - 1],
        active,
        trail: splitJourneys(points),
        start: points[0],
        end: active ? null : points[points.length - 1],
        segment: null,
        pins: list.filter((f) => !used.has(keyOf(f))),
        joined
      };
    }
  }

  if (latest.track === true) {
    return Object.assign(emptyModel(), { mode: 'plain', latest, pins: list.slice(1) });
  }

  const prev = list[1] || null;
  let segment = null;
  if (prev) {
    const meters = haversineMeters(prev, latest);
    const radius = Number.isFinite(prev.accuracy) && prev.accuracy > 0 ? prev.accuracy : 0;
    const gapMs = hasTime(prev) && hasTime(latest) ? Math.max(0, latest.t - prev.t) : null;
    // Q5: inside the last ping's accuracy circle the phone has not provably moved.
    segment = { from: prev, to: latest, meters, gapMs, same: meters <= radius, radius };
  }
  return Object.assign(emptyModel(), { mode: 'spot', latest, segment, pins: list.slice(2) });
}

/** "less than a minute", "47 min", "3 h 5 min", "3 days". */
function formatGap(ms) {
  if (!Number.isFinite(ms) || ms < 0) return '';
  const min = Math.floor(ms / 60000);
  if (min < 1) return 'less than a minute';
  if (min < 60) return min + ' min';
  const h = Math.floor(min / 60);
  if (h < 48) return h + ' h' + (min % 60 ? ' ' + (min % 60) + ' min' : '');
  const d = Math.floor(h / 24);
  return d + (d === 1 ? ' day' : ' days');
}

/** Text written on the Locate now jump: "2.2 km · 47 min". */
function arcLabel(segment) {
  if (!segment) return '';
  const gap = formatGap(segment.gapMs);
  return formatDistance(segment.meters) + (gap ? ' · ' + gap : '');
}

function trailMeters(trail) {
  return trail.reduce((sum, j) => sum + pathMeters(j), 0);
}

/** The line under the toolbar for this model. [fmt] formats epoch millis. */
function mapReadout(model, fmt) {
  const time = typeof fmt === 'function' ? fmt : formatTime;
  if (!model) return '';
  if (model.mode === 'track') {
    const total = formatDistance(trailMeters(model.trail));
    const startT = model.start && hasTime(model.start) ? model.start.t : null;
    if (model.active) {
      const last = model.trail.length ? model.trail[model.trail.length - 1] : [];
      if (last.length < 2) return '📍 Tracking · first point at ' + time(startT);
      const step = haversineMeters(last[last.length - 2], last[last.length - 1]);
      return '📍 ' + formatDistance(step) + ' from the previous point · path ' + total + ' since ' + time(startT);
    }
    const endT = model.end && hasTime(model.end) ? model.end.t : null;
    const dur = startT !== null && endT !== null ? formatGap(endT - startT) : '';
    return '🧭 Trip ' + total + ' · ' + time(startT) + ' → ' + time(endT) + (dur ? ' (' + dur + ')' : '');
  }
  if (model.mode === 'spot') {
    const s = model.segment;
    if (!s) return '📍 First location for this phone';
    const prevT = hasTime(s.from) ? s.from.t : null;
    if (s.same) return '📍 Same place as ' + time(prevT) + (s.radius > 0 ? ' (within ' + formatDistance(s.radius) + ')' : '');
    const gap = formatGap(s.gapMs);
    return '📍 ' + formatDistance(s.meters) + ' from the last ping (' + time(prevT) + ')' + (gap ? ' · ' + gap + ' apart' : '');
  }
  return '';
}

module.exports = { validFix, buildMapModel, formatGap, arcLabel, mapReadout };
