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

// ---------- Calls table (1.21.0) ----------

test('Calls has the three type chips, Copy table and Reset columns', () => {
  const html = read('src/renderer/index.html');
  const bar = /<div class="calls-bar">([\s\S]*?)<div id="callsEmpty"/.exec(html);
  assert.ok(bar, 'calls bar not found');
  const kinds = [...bar[1].matchAll(/class="chip-check on" data-kind="(\w+)" aria-pressed="true"/g)].map((m) => m[1]);
  assert.deepEqual(kinds, ['in', 'out', 'missed'], 'all three chips, ticked when the app opens');
  for (const label of ['Incoming', 'Outgoing', 'Missed']) assert.ok(bar[1].includes('<span>' + label + ' (<span class="n">0</span>)</span>'), label);
  assert.match(bar[1], /<button id="callsCopy"[^>]*>[\s\S]*Copy table<\/button>/);
  assert.match(bar[1], /<button id="callsResetCols" class="link" type="button" hidden>Reset columns<\/button>/);
  assert.match(bar[1], /id="callsSearch"/, 'the search box stays');
});

test('every heading but the last has a line to drag, and the columns match the shared list', () => {
  const html = read('src/renderer/index.html');
  const { COLUMNS, RESIZABLE, COLUMN_LABELS } = require('../src/shared/callstable.js');
  const table = /<table id="callsTable"[\s\S]*?<\/table>/.exec(html)[0];
  assert.deepEqual([...table.matchAll(/<col data-col="(\w+)">/g)].map((m) => m[1]), COLUMNS);
  const heads = [...table.matchAll(/<th[^>]*data-col="(\w+)"[^>]*>([^<]*)/g)].map((m) => [m[1], m[2]]);
  assert.deepEqual(heads, COLUMNS.map((k) => [k, COLUMN_LABELS[k]]));
  assert.deepEqual([...table.matchAll(/<span class="col-grip" data-col="(\w+)"/g)].map((m) => m[1]), RESIZABLE);
  assert.doesNotMatch(table, /<th data-col="time">Time<span/, 'Time takes the width that is left');
});

test('dragged widths switch the table to a fixed layout, default widths leave it as it was', () => {
  const css = read('src/renderer/styles.css');
  assert.match(rule(css, 'table.calls.fixed'), /table-layout:\s*fixed/);
  assert.match(rule(css, '.col-grip'), /cursor:\s*col-resize/);
  const app = read('src/renderer/app.js');
  assert.match(app, /table\.classList\.toggle\('fixed', !!widths\);/);
  assert.match(app, /show\('callsResetCols', !!widths\);/);
  // A press on a line without moving must not freeze the widths.
  assert.match(app, /if \(moved\) \{ state\.callsWidths = hadWidths \? widths : null; setCallWidths\(moved\); \}/);
});

test('Copy table goes through the main process with text and an Excel table', () => {
  assert.match(read('src/preload.js'), /copyTable: \(table\) => ipcRenderer\.invoke\('clip:writeTable', \{ text: String\(table\.text\), html: String\(table\.html\) \}\)/);
  const main = read('src/main.js');
  assert.match(main, /ipcMain\.handle\('clip:writeTable'/);
  assert.match(main, /clipboard\.write\(\{ text, html \}\);/);
  const app = read('src/renderer/app.js');
  // The copy is built from what the table shows, not from the full call list.
  assert.match(app, /tableCopy\(state\.callsView \|\| \{ header: \[\], groups: \[\] \}\)/);
  assert.match(app, /state\.callsView = view;/);
});
