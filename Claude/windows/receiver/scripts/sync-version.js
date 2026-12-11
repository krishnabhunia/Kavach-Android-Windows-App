// Kavach keeps ONE version for all its apps: Claude/VERSION.
// This copies it into package.json (the version Electron and electron-builder
// read) before every build, so the Windows app always matches the Android apps.
'use strict';
const fs = require('fs');
const path = require('path');

const versionFile = path.join(__dirname, '..', '..', '..', 'VERSION');
const pkgFile = path.join(__dirname, '..', 'package.json');
const lockFile = path.join(__dirname, '..', 'package-lock.json');

const raw = fs.readFileSync(versionFile, 'utf8').trim();
if (!/^\d+\.\d+(\.\d+)?$/.test(raw)) {
  console.error(`Claude/VERSION must be x.y or x.y.z, got '${raw}'`);
  process.exit(1);
}
// npm/semver needs three parts; x.y is stored as x.y.0.
const semver = raw.split('.').length === 2 ? raw + '.0' : raw;
const pkg = JSON.parse(fs.readFileSync(pkgFile, 'utf8'));
if (pkg.version !== semver) {
  pkg.version = semver;
  fs.writeFileSync(pkgFile, JSON.stringify(pkg, null, 2) + '\n');
  console.log(`package.json version -> ${semver}`);
} else {
  console.log(`package.json version already ${semver}`);
}
// Keep the lock file's root version in step too.
if (fs.existsSync(lockFile)) {
  const lock = JSON.parse(fs.readFileSync(lockFile, 'utf8'));
  if (lock.version !== semver || (lock.packages && lock.packages[''] && lock.packages[''].version !== semver)) {
    lock.version = semver;
    if (lock.packages && lock.packages['']) lock.packages[''].version = semver;
    fs.writeFileSync(lockFile, JSON.stringify(lock, null, 2) + '\n');
  }
}
