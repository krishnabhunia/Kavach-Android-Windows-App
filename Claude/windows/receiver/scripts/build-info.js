#!/usr/bin/env node
'use strict';
// Writes src/shared/build-info.json with the time of this build. About Us shows
// it as "Released on <date>". Run by "npm run dist" just before packaging, so
// the date is the day the release was built - not the day someone installs it.
const fs = require('fs');
const path = require('path');

const out = path.join(__dirname, '..', 'src', 'shared', 'build-info.json');
const info = { builtAt: new Date().toISOString() };
const tmp = out + '.tmp';
fs.writeFileSync(tmp, JSON.stringify(info) + '\n');
fs.renameSync(tmp, out);
console.log('build-info.json builtAt -> ' + info.builtAt);
