'use strict';

// Gates for defects that only show on screen. Each one failed on 1.19.x.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..');
const read = (p) => fs.readFileSync(path.join(root, p), 'utf8');
const rule = (css, selector) => {
  const m = new RegExp('(^|\\n)' + selector.replace(/[.#]/g, '\\$&') + '\\s*\\{([^}]*)\\}').exec(css);
  return m ? m[2] : null;
};
const zIndex = (body) => {
  const m = /z-index:\s*(-?\d+)/.exec(body || '');
  return m ? Number(m[1]) : null;
};

test('the map keeps its own stacking context, below every overlay', () => {
  const css = read('src/renderer/styles.css');
  const map = rule(css, '#map');
  assert.ok(map, '#map rule not found');
  // Leaflet's panes use z-index 400-1000; without isolation they cover the Settings panel.
  assert.match(map, /isolation:\s*isolate/);
  assert.equal(zIndex(map), 0);
  for (const overlay of ['.settings', '.menu', '.sheet-backdrop']) {
    const z = zIndex(rule(css, overlay));
    assert.ok(z !== null && z > 0, overlay + ' must sit above the map, got z-index ' + z);
  }
});

test('"Released on" comes from the build, never from the installed files', () => {
  const main = read('src/main.js');
  assert.doesNotMatch(main, /mtime/, 'main.js must not read a file time: that is the install date');
  assert.match(main, /build-info\.json/);
  assert.match(main, /releaseDateFromBuildInfo/);
  const pkg = JSON.parse(read('package.json'));
  // build-info must be written before packaging, and src/shared/** is packaged.
  assert.match(pkg.scripts.dist, /npm run build-info && electron-builder/);
  assert.ok(pkg.build.files.includes('src/shared/**'));
  assert.match(read('.gitignore'), /src\/shared\/build-info\.json/);
});

test('an error does not follow the parent to another tab', () => {
  const app = read('src/renderer/app.js');
  assert.match(app, /addEventListener\('click', \(\) => \{ clearError\(\); selectTab\(tab\.dataset\.tab\); \}\)/);
});

test('the duration dropdown follows the running request, and a dead request is given up', () => {
  const app = read('src/renderer/app.js');
  assert.match(app, /if \(active\) showTrackDuration\(state\.track\.durationMin\);/);
  assert.match(app, /checkTrackPending\(\);/);
  // An expired request is only SHOWN as expired: the listener must stay, so a late
  // "running" from the phone (or a PC back online) restores the real state.
  const body = /function checkTrackPending\(\) \{([\s\S]*?)\n\}/.exec(app);
  assert.ok(body, 'checkTrackPending not found');
  assert.doesNotMatch(body[1], /stop\('track'\)/);
  assert.match(app, /if \(!trackActive\(server\)\) stop\('track'\);/);
  assert.match(app, /status: effectiveStatus\(d\.get\('status'\) \|\| 'running', requestedAt, durationMin, Date\.now\(\)\)/);
});

// ---------- Calls table (KC-A-r1) ----------

test('Calls starts on All calls with one active quick filter and no stale copy', () => {
  const html = read('src/renderer/index.html');
  const panel = /<section id="panel-calls"[\s\S]*?<\/section>/.exec(html)[0];
  const filters = [...panel.matchAll(/data-kind="(\w+)" aria-pressed="(\w+)"/g)];
  assert.deepEqual(filters.map((m) => [m[1], m[2]]), [
    ['all', 'true'], ['in', 'false'], ['out', 'false'], ['missed', 'false']
  ]);
  for (const label of ['All calls', 'Incoming', 'Outgoing', 'Missed', 'Copy table', 'Reset widths']) {
    assert.ok(panel.includes(label), label);
  }
  assert.match(panel, /id="callsCopy"[^>]*disabled/);
  assert.match(panel, /id="callsCopyCount">0</);
  assert.match(panel, /id="callsSearch"/);
  assert.match(panel, /id="callsRecover"/);
});

test('the six headings match the clipboard order and each has a focusable divider', () => {
  const { COLUMNS, COLUMN_LABELS } = require('../src/shared/callstable.js');
  const table = /<table id="callsTable"[\s\S]*?<\/table>/.exec(read('src/renderer/index.html'))[0];
  assert.deepEqual([...table.matchAll(/<col data-col="(\w+)">/g)].map((m) => m[1]), COLUMNS);
  const heads = [...table.matchAll(/<th[^>]*data-col="(\w+)"[^>]*>([^<]*)/g)].map((m) => [m[1], m[2]]);
  assert.deepEqual(heads, COLUMNS.map((k) => [k, COLUMN_LABELS[k]]));
  const grips = [...table.matchAll(/class="col-grip" data-col="(\w+)"[^>]*role="separator"[^>]*tabindex="0"/g)];
  assert.deepEqual(grips.map((m) => m[1]), COLUMNS);
  const css = read('src/renderer/styles.css');
  assert.match(rule(css, 'table.calls'), /table-layout:\s*fixed/);
  assert.match(rule(css, '.col-grip'), /cursor:\s*col-resize/);
  assert.match(rule(css, '#callsScroll'), /overflow:\s*auto/);
});

test('Copy table and its count follow expanded rows and are cleared on feed changes', () => {
  const app = read('src/renderer/app.js');
  const render = /function renderCallsView\(\) \{([\s\S]*?)\n\}/.exec(app)[1];
  assert.match(render, /if \(!isGroupOpen\('calls', g.bucket\)\) continue;[\s\S]*visible.push\(cells\)/);
  assert.match(render, /updateCallsCount\(visible, filtered.length\)/);
  const clear = /function clearFeeds\(\) \{([\s\S]*?)\n\}/.exec(app)[1];
  assert.match(clear, /state\.calls = \[\];[\s\S]*clearCallFilters\(\)/);
  assert.match(app, /\$\('callsSearch'\).value = state.callsQuery = ''/);
  assert.match(app, /tableCopy\(state\.callsView\)/);
  assert.match(app, /\$\('callsCopy'\).disabled = !n/);
});

test('Copy table goes through the main process with text and an Excel table', () => {
  assert.match(read('src/preload.js'), /copyTable: \(table\) => ipcRenderer\.invoke\('clip:writeTable', \{ text: String\(table\.text\), html: String\(table\.html\) \}\)/);
  const main = read('src/main.js');
  assert.match(main, /ipcMain\.handle\('clip:writeTable'/);
  assert.match(main, /clipboard\.write\(\{ text, html \}\);/);
});

// KL-r1 (1.23.0): the map used to join ALL recent fixes with one dashed line,
// chaining unrelated Locate now pins. Lines now come only from the map model.
test('map lines come only from the KL-r1 model: trail per session, one Locate now arc', () => {
  const app = read('src/renderer/app.js');
  const draw = read('src/renderer/mapdraw.js');
  assert.doesNotMatch(app, /L\.polyline\(/, 'app.js must not draw lines itself; mapdraw.js draws the model');
  assert.doesNotMatch(app, /journeysOf|renderDistance/);
  assert.match(app, /buildMapModel\(fixes, currentSession\(\)\)/);
  assert.match(app, /drawModel\(L, state\.map, state\.mapLayer, model, formatTime\)/);
  // The session trail is read by cmdId alone: equality only, so no composite index is needed.
  const trail = /function watchTrail\([\s\S]*?\n\}/.exec(app);
  assert.ok(trail, 'watchTrail not found');
  assert.match(trail[0], /where\('cmdId', '==', cmdId\), limit\(TRAIL_LIMIT\)/);
  assert.doesNotMatch(trail[0], /orderBy/);
  // Dashed lines are only the Locate now jump; the tracking trail is solid.
  const dashed = draw.match(/dashArray/g) || [];
  assert.equal(dashed.length, 1);
  const jump = /function drawJump\([\s\S]*?\n\}/.exec(draw);
  assert.ok(jump && /dashArray/.test(jump[0]), 'the dash belongs to drawJump');
  // A child switch drops the old trail listener (Q2).
  assert.match(app, /stop\('track'\);\r?\n  stop\('trail'\);\r?\n  state\.track = \{ cmdId: null/); // CRLF on the Windows runner
});

// Codex review on PR #80: Leaflet places a marker icon with an inline transform,
// so a keyframe transform on the icon root moved the live pulse to the map corner.
test('the live pulse animates an inner element, never the Leaflet icon root', () => {
  const css = read('src/renderer/styles.css');
  const root = rule(css, '.map-pulse');
  assert.ok(root, '.map-pulse rule not found');
  assert.doesNotMatch(root, /animation|transform/);
  assert.match(css, /\.map-pulse span \{[^}]*animation: map-pulse/);
  assert.match(read('src/renderer/mapdraw.js'), /pinIcon\(L, 'map-pulse', '<span><\/span>', 20\)/);
  // The same trap for every other divIcon class drawn on the map.
  for (const cls of ['.map-start', '.map-stop', '.map-arrow']) {
    assert.doesNotMatch(rule(css, cls) || '', /animation|transform/, cls + ' root must not set transform');
  }
});
