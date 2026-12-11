'use strict';

// Kavach Desktop — Electron main process.
// Owns the window, the Firebase web-config file and the tile-request headers.

const { app, BrowserWindow, ipcMain, Menu, session, shell } = require('electron');
const fs = require('fs');
const path = require('path');
const { parseFirebaseConfig } = require('./shared/config.js');
const updater = require('./updater.js');

const CONFIG_FILE = 'firebase-config.json';
// Written by 'Use a different Firebase project': skip config files outside the
// app's data folder until a new config is saved, so the reset really resets.
const RESET_MARKER = 'config-reset';
const REPO_URL = 'https://github.com/krishnabhunia/kavach-android-windows-app';

function log(...args) {
  console.error('[KavachDesktop]', ...args);
}

/** Where a config file may live, in the order they are tried. */
function configCandidates() {
  const list = [path.join(app.getPath('userData'), CONFIG_FILE)];
  if (fs.existsSync(path.join(app.getPath('userData'), RESET_MARKER))) return list;
  // electron-builder's portable exe sets this to the folder holding the .exe.
  if (process.env.PORTABLE_EXECUTABLE_DIR) {
    list.push(path.join(process.env.PORTABLE_EXECUTABLE_DIR, CONFIG_FILE));
  }
  if (!app.isPackaged) list.push(path.join(__dirname, '..', CONFIG_FILE));
  return list;
}

function readConfig() {
  for (const file of configCandidates()) {
    try {
      if (!fs.existsSync(file)) continue;
      const parsed = parseFirebaseConfig(fs.readFileSync(file, 'utf8'));
      if (parsed.ok) return { config: parsed.config, source: file };
      log('Ignoring invalid config at', file, parsed.error);
    } catch (e) {
      log('Could not read config at', file, e);
    }
  }
  return { config: null, source: null };
}

function saveConfig(text) {
  const parsed = parseFirebaseConfig(text);
  if (!parsed.ok) return parsed;
  try {
    const file = path.join(app.getPath('userData'), CONFIG_FILE);
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify(parsed.config, null, 2), 'utf8');
    fs.rmSync(path.join(app.getPath('userData'), RESET_MARKER), { force: true });
    return { ok: true, config: parsed.config };
  } catch (e) {
    log('Saving config failed', e);
    return { ok: false, error: 'Could not save the config: ' + e.message };
  }
}

function clearConfig() {
  try {
    const dir = app.getPath('userData');
    fs.mkdirSync(dir, { recursive: true });
    fs.rmSync(path.join(dir, CONFIG_FILE), { force: true });
    fs.writeFileSync(path.join(dir, RESET_MARKER), new Date().toISOString(), 'utf8');
    return { ok: true };
  } catch (e) {
    log('Clearing config failed', e);
    return { ok: false, error: e.message };
  }
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1180,
    height: 780,
    minWidth: 860,
    minHeight: 560,
    title: 'Kavach Desktop ' + app.getVersion(),
    backgroundColor: '#ffffff',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false
    }
  });

  // External links open in the default browser, never inside the app.
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('https://')) shell.openExternal(url);
    return { action: 'deny' };
  });
  // Block navigation away from the app page, but allow the page to reload
  // itself (used after the Firebase project is reset).
  win.webContents.on('will-navigate', (e, url) => {
    if (url !== win.webContents.getURL()) e.preventDefault();
  });

  win.loadFile(path.join(__dirname, 'renderer', 'index.html'));
}

// OpenStreetMap's tile policy asks for an identifying User-Agent and Referer;
// a file:// page sends no Referer, so add both for tile requests only.
function identifyTileRequests() {
  session.defaultSession.webRequest.onBeforeSendHeaders(
    { urls: ['https://tile.openstreetmap.org/*'] },
    (details, callback) => {
      details.requestHeaders['Referer'] = REPO_URL;
      details.requestHeaders['User-Agent'] = 'KavachDesktop/' + app.getVersion() + ' (+' + REPO_URL + ')';
      callback({ requestHeaders: details.requestHeaders });
    }
  );
}

if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', () => {
    const [win] = BrowserWindow.getAllWindows();
    if (win) {
      if (win.isMinimized()) win.restore();
      win.focus();
    }
  });

  app.whenReady().then(() => {
    Menu.setApplicationMenu(null);
    identifyTileRequests();
    ipcMain.handle('config:get', () => readConfig());
    ipcMain.handle('config:save', (_e, text) => saveConfig(text));
    ipcMain.handle('config:clear', () => clearConfig());
    ipcMain.handle('app:version', () => app.getVersion());
    ipcMain.handle('update:check', () => updater.check());
    ipcMain.handle('update:apply', (e) =>
      updater.apply((text) => { if (!e.sender.isDestroyed()) e.sender.send('update:status', String(text)); }));
    createWindow();
  });

  app.on('window-all-closed', () => app.quit());
}
