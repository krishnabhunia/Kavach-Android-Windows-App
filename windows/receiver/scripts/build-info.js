#!/usr/bin/env node
'use strict';
// Writes src/shared/build-info.json with the time of this build. About Us shows
// it as "Released on <date>". Run by "npm run dist" just before packaging, so
// the date is the day the release was built - not the day someone installs it.
const fs = require('fs');
const path = require('path');

const out = path.join(__dirname, '..', 'src', 'shared', 'build-info.json');
// KAVACH_BUILD_LABEL (set by the release workflow) names the exact build:
// "1.24.0" for a full release, "1.24.0-beta.412" for a pull-request build.
const label = String(process.env.KAVACH_BUILD_LABEL || '').trim();
const info = { builtAt: new Date().toISOString() };
if (/^[0-9A-Za-z.\-]{1,40}$/.test(label)) info.label = label;
const tmp = out + '.tmp';
fs.writeFileSync(tmp, JSON.stringify(info) + '\n');
fs.renameSync(tmp, out);
console.log('build-info.json builtAt -> ' + info.builtAt + (info.label ? ', label -> ' + info.label : ''));
