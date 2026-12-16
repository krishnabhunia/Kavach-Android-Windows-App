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
