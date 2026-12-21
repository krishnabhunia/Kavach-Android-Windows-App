// Leaflet drawing for the Location map (design KL-r1). Kept apart from app.js
// so a plain test page can draw a model with exactly this code.
//   Live tracking: every point of the session, solid blue, Start (S) -> Stop.
//   Locate now:    ONE dashed red arc, last ping -> new fix, with "distance · gap".
//   Older fixes:   grey pins, never joined.
import { arcPoints } from '../shared/geo.js';
import { arcLabel } from '../shared/mapmodel.js';

// Above this many points the trail is drawn as a line only, without a dot per fix.
export const TRAIL_DOTS_MAX = 300;

function pinIcon(L, className, html, size) {
  return L.divIcon({ className, html: html || '', iconSize: [size, size], iconAnchor: [size / 2, size / 2] });
}

export function drawModel(L, map, layer, model, formatTime) {
  // Older fixes: grey, never joined (Q6).
  model.pins.slice().reverse().forEach((f) => {
    L.circleMarker([f.lat, f.lng], { radius: 5, color: '#ffffff', weight: 2, fillColor: '#9aa6b8', fillOpacity: 1 })
      .bindTooltip(formatTime(f.t))
      .addTo(layer);
  });
  if (model.mode === 'track') {
    drawTrail(L, layer, model, formatTime);
  } else if (model.mode === 'spot' && model.segment) {
    if (!model.segment.same) drawJump(L, map, layer, model.segment); // Q5: no line inside the accuracy circle
    const p = model.segment.from;
    L.circleMarker([p.lat, p.lng], { radius: 7, color: '#1A3E8C', weight: 4, fillColor: '#ffffff', fillOpacity: 1 })
      .bindTooltip('Last ping: ' + formatTime(p.t))
      .addTo(layer);
  }
  if (model.mode === 'track' && !model.active) return; // the Stop marker is the latest point
  drawLatest(L, layer, model.latest, model.mode === 'track', formatTime);
}

function drawTrail(L, layer, model, formatTime) {
  const opacity = model.active ? 1 : 0.7;
  const all = model.trail.flat();
  model.trail.forEach((j) => {
    if (j.length < 2) return;
    const line = j.map((p) => [p.lat, p.lng]);
    L.polyline(line, { color: '#ffffff', weight: 8, opacity: 0.9, interactive: false }).addTo(layer);
    L.polyline(line, { color: '#1A3E8C', weight: 4, opacity }).addTo(layer);
  });
  if (all.length <= TRAIL_DOTS_MAX) {
    all.slice(1, -1).forEach((p) => {
      L.circleMarker([p.lat, p.lng], { radius: 4, color: '#1A3E8C', weight: 2, fillColor: '#ffffff', fillOpacity: 1, opacity })
        .bindTooltip(formatTime(p.t))
        .addTo(layer);
    });
  }
  const s = model.start;
  L.marker([s.lat, s.lng], { icon: pinIcon(L, 'map-start', 'S', 22), keyboard: false })
    .bindTooltip('Start: ' + formatTime(s.t))
    .addTo(layer);
  if (!model.active && model.end && all.length > 1) {
    const e = model.end;
    L.marker([e.lat, e.lng], { icon: pinIcon(L, 'map-stop', '', 18), keyboard: false })
      .bindTooltip('Stopped: ' + formatTime(e.t))
      .addTo(layer);
  }
}

// The Locate now jump: one dashed red arc with an arrow and "distance · gap".
function drawJump(L, map, layer, segment) {
  const pts = arcPoints(segment.from, segment.to);
  if (pts.length < 2) return;
  const line = pts.map((p) => [p.lat, p.lng]);
  L.polyline(line, { color: '#ffffff', weight: 7, opacity: 0.9, interactive: false }).addTo(layer);
  L.polyline(line, { color: '#C00000', weight: 3, dashArray: '10 7', lineCap: 'round' }).addTo(layer);
  // Arrow about 85% along, turned along the arc. Mercator keeps angles, so the
  // angle measured at zoom 0 holds at every zoom.
  const i = Math.max(1, Math.round((pts.length - 1) * 0.85));
  const a = map.project([pts[i - 1].lat, pts[i - 1].lng], 0);
  const b = map.project([pts[i].lat, pts[i].lng], 0);
  const deg = Math.atan2(b.y - a.y, b.x - a.x) * 180 / Math.PI;
  L.marker([pts[i].lat, pts[i].lng], {
    icon: pinIcon(L, 'map-arrow', '<span style="transform:rotate(' + deg.toFixed(1) + 'deg)">➤</span>', 18),
    keyboard: false, interactive: false
  }).addTo(layer);
  const mid = pts[Math.floor(pts.length / 2)];
  L.circleMarker([mid.lat, mid.lng], { radius: 1, opacity: 0, fillOpacity: 0, interactive: false })
    .bindTooltip(arcLabel(segment), { permanent: true, direction: 'center', className: 'map-arc-label' })
    .addTo(layer);
}

function drawLatest(L, layer, f, live, formatTime) {
  if (typeof f.accuracy === 'number' && f.accuracy > 0) {
    L.circle([f.lat, f.lng], { radius: f.accuracy, color: '#C00000', weight: 1, fillOpacity: 0.08, interactive: false })
      .addTo(layer);
  }
  // The pulse animates an inner span: Leaflet positions the icon root with its
  // own inline transform, which a keyframe transform on the root would replace.
  if (live) L.marker([f.lat, f.lng], { icon: pinIcon(L, 'map-pulse', '<span></span>', 20), keyboard: false, interactive: false }).addTo(layer);
  L.circleMarker([f.lat, f.lng], { radius: 9, color: '#ffffff', weight: 3, fillColor: '#C00000', fillOpacity: 1 })
    .bindTooltip('Latest: ' + formatTime(f.t))
    .addTo(layer);
}
