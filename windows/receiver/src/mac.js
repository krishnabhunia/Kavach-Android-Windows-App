'use strict';

// Kavach Desktop on the Mac (main process): the Mac menu, the menu-bar icon,
// "Open at login" and replacing the app with a new version. Everything else is
// the same code as on Windows. The rules themselves are in shared/mac.js.

const { app, nativeImage, shell } = require('electron');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { spawn } = require('child_process');
const { RELEASES_PAGE } = require('./shared/update.js');
const { bundlePath, canReplaceAt, loginAgentFile, loginAgentPlist, UPDATE_SCRIPT, updateArgs, systemLabel } = require('./shared/mac.js');

const isMac = process.platform === 'darwin';

// Kavach shield for the menu bar, 36x36 PNG shown at 18 points (2x). Black with
// transparency: macOS draws a "template" image light or dark to suit the menu bar.
const MENU_BAR_PNG = 'iVBORw0KGgoAAAANSUhEUgAAACQAAAAkCAYAAADhAJiYAAADTklEQVR4XtWYO6tVSRCFP9/4AjPBQDCWAQPxFQwqjIEGomAkGAoGgj/AwMBQMDTRxFAQjCcQU9FkgoERA1+goTAjzKDjg+/SS8p2n3v2OeciuGBz9t63etXqququ3hfmx2pg7cBw362Zl3bVjAO119lH4HMbuw44AmwEfgf+be9j+wmWrhVDiPtZ/wJcBZ40cQp8BlwD9nfeHes1awC+wVBKdgAXgAfA/0WIEavPinsIXAJ2duJmTmk/k83ASeAO8LaI0OmHkj6fFeY7U+Sz1zvgLnAalrgqZqq1fcB14Hknwkh4Vafep64iJOLy7K9cch4aU1Dm18uUGO5KlJT0IiIutpPE9nbaP2q+4nci3jQxkvQpUdAQ+WvgxYhIJmqpN31NxZ/NaU3BUPitjXvAWWAbsKnVydhak1NfU/FXm2lfE4bZmbnCLg6sngpX43ngPvC+i1yK3199TUUVlE3NmVyGpb2nwq0hq3LSfrW7jZUjfJnszIIy8NeiQsfuJYqZhNjUjVCORGeioKFeNATbg7Y6sNBN3XJIeoVjffZ3KpabZUUczNOTsjLT+5bFWEE/DD+toIW6dMMojrERclUsilEcQ4LquxSiO/GiCEct7u/81xe5T39JwxR72pIfFfYOaZ5yiMobX191DAmqnT4CDjSieZe9IuQQckaUvsRg6WST9CBV9x1F/A3samRj6y6OFOBYOdI60u31JQY36ERjexusKAncmb2/2Qavn6GYYuvYnDBzplKgvhK1QUTprUKQaPl7oo0a0wZi45jKkQnqY2J0gnTuvR1Jjqj/AIeLqKEi913EaOsYl3wik3TpIyeEZZGD940uSunQHsyOFYY03XT4QBtt6/kn0ZFbjDrkS2zh+oXwtItURPl7BdgwMDXf+bdqW1Mmp9z6GL2NRPlB4L8W7jjIStHJH+2gvhXY0u59lwWRNCVlcsk5OjoVEXWm1ED9GKz3r4CXZX/p7VKDcs0lJsiqO16+TFMHqY3eeT2Lx1YbOaauqjGIKP+hUGuq/yrpnyPUMY5dETFB0meDvN2lZpIQI6htmuqoFTULKuGp7utWUVWYPUqbfkIrjmwJwTngcYmY974LZlrai6AP/1Hgt45wxVM0BkNOFxLyBS9idZwd4BH+AAAAAElFTkSuQmCC';

function log(...args) {
  console.error('[KavachDesktop] mac:', ...args);
}

/** The app bundle this program runs from, or null in a development run. */
function bundle() {
  return bundlePath(process.execPath);
}

/** True when the app can replace itself where it sits (see shared/mac.js) and may write there. */
function canSwap() {
  const b = bundle();
  if (!b || !canReplaceAt(b)) return false;
  try {
    fs.accessSync(path.dirname(b), fs.constants.W_OK);
    fs.accessSync(b, fs.constants.W_OK);
    return true;
  } catch (e) {
    return false;
  }
}

function updateLogFile() {
  return path.join(app.getPath('userData'), 'updates', 'mac-update.log');
}

/**
 * Starts the script that waits for this app to close, puts the app from the
 * disk image [dmg] in its place and opens it again. Resolves once macOS has
 * really started the script; the caller then closes the app.
 */
function swap(dmg, hidden) {
  const b = bundle();
  if (!b || !canSwap()) return Promise.reject(new Error('Kavach Desktop cannot replace itself where it is'));
  const dir = path.join(app.getPath('userData'), 'updates');
  fs.mkdirSync(dir, { recursive: true });
  const script = path.join(dir, 'mac-update.sh');
  fs.writeFileSync(script, UPDATE_SCRIPT, { encoding: 'utf8', mode: 0o700 });
  return new Promise((resolve, reject) => {
    const child = spawn('/bin/sh', [script, ...updateArgs(process.pid, dmg, b, hidden, updateLogFile())],
      { detached: true, stdio: 'ignore' });
    child.once('error', reject);
    child.once('spawn', () => { child.unref(); resolve(); });
  });
}

/** Settings › Start-up › "Open Kavach Desktop at login": writes or removes the launch agent. */
function setOpenAtLogin(on) {
  const file = loginAgentFile(os.homedir());
  try {
    const b = bundle();
    if (on && b) {
      const text = loginAgentPlist(b);
      let same = false;
      try { same = fs.readFileSync(file, 'utf8') === text; } catch (e) { same = false; }
      if (!same) {
        fs.mkdirSync(path.dirname(file), { recursive: true });
        fs.writeFileSync(file, text, 'utf8');
      }
    } else if (fs.existsSync(file)) {
      fs.rmSync(file, { force: true });
    }
  } catch (e) {
    log('Open at login could not be changed', e && e.message ? e.message : e);
    throw e;
  }
}

/** The menu-bar icon (the tray icon of Windows). */
function menuBarImage() {
  const img = nativeImage.createFromBuffer(Buffer.from(MENU_BAR_PNG, 'base64'), { scaleFactor: 2 });
  img.setTemplateImage(true);
  return img;
}

/**
 * The Mac menu. Windows has no menu; on the Mac it is where Settings (⌘,),
 * Quit (⌘Q) and the Edit shortcuts (⌘C, ⌘V, ⌘A) come from.
 * [actions]: { settings(group), quit() }.
 */
function menuTemplate(actions) {
  return [
    {
      label: app.name,
      submenu: [
        { label: 'About Kavach Desktop', click: () => actions.settings('about') },
        { type: 'separator' },
        { label: 'Settings…', accelerator: 'Command+,', click: () => actions.settings(null) },
        { type: 'separator' },
        { role: 'hide', label: 'Hide Kavach Desktop' },
        { role: 'hideOthers' },
        { role: 'unhide' },
        { type: 'separator' },
        { label: 'Quit Kavach Desktop', accelerator: 'Command+Q', click: () => actions.quit() }
      ]
    },
    { role: 'editMenu' },
    { role: 'windowMenu' },
    { role: 'help', submenu: [{ label: 'Kavach releases on GitHub', click: () => { shell.openExternal(RELEASES_PAGE); } }] }
  ];
}

/** "macOS 15.2 (arm64)" for About Us and the feedback mail. */
function systemName() {
  let v = '';
  try { v = process.getSystemVersion(); } catch (e) { v = ''; }
  return systemLabel(v, os.arch());
}

module.exports = { isMac, bundle, canSwap, swap, setOpenAtLogin, menuBarImage, menuTemplate, systemName };
