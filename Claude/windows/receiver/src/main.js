'use strict';

// Kavach Desktop — Electron main process.
// Owns the window, the Firebase web-config file and the tile-request headers.

const { app, BrowserWindow, ipcMain, Menu, Tray, nativeImage, session, shell } = require('electron');
const os = require('os');
const fs = require('fs');
const path = require('path');
const { parseFirebaseConfig } = require('./shared/config.js');
const updater = require('./updater.js');
const { isAllowedExternal, formatReleaseDate } = require('./shared/settings.js');

const CONFIG_FILE = 'firebase-config.json';
// Written by 'Use a different Firebase project': skip config files outside the
// app's data folder until a new config is saved, so the reset really resets.
const RESET_MARKER = 'config-reset';
const REPO_URL = 'https://github.com/krishnabhunia/kavach-android-windows-app';
const SETTINGS_FILE = 'desktop-settings.json';
// Kavach shield, 32x32 PNG (tray icon).
const TRAY_PNG = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAA90lEQVR4XtWX3Q3CMAyEC2IK2AWGgjFgKNiFrgHqQyXXxOez3Urke6qaxHf+SaUOQ+8cz/dPJYdd5jASHV+3UMzQ5ki2rBHXQETUApkxDawhrGkZWRjYQtSryj4zhJL381oKccielsLz8+nyCIcLGfCyleusGcqAJ9yCrUp5BqosDLAfjypS578qYMEOlIY510cFtqSfCjD9lLD7fyqAriIbFO3T8ZstqJiIiE+YM4BMZLDiwSG0DllZWu9RMtDABGsiIw5bIPFMZMVpAwj2Zli4LZiJDiW7nzaA5kHDiqda4AX31jWhCnjtiIqnKmCZyIivQvVn5gupAmmnu1o8gwAAAABJRU5ErkJggg==';

let mainWindow = null;
let tray = null;
let quitting = false;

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

// ---------- Desktop settings (Settings → Start-up) ----------

function readSettings() {
  const defaults = { startWithWindows: false, closeToTray: true };
  try {
    const file = path.join(app.getPath('userData'), SETTINGS_FILE);
    if (!fs.existsSync(file)) return defaults;
    const v = JSON.parse(fs.readFileSync(file, 'utf8'));
    return {
      startWithWindows: typeof v.startWithWindows === 'boolean' ? v.startWithWindows : defaults.startWithWindows,
      closeToTray: typeof v.closeToTray === 'boolean' ? v.closeToTray : defaults.closeToTray
    };
  } catch (e) {
    log('Reading settings failed', e);
    return defaults;
  }
}

function writeSettings(patch) {
  const next = { ...readSettings() };
  if (patch && typeof patch.startWithWindows === 'boolean') next.startWithWindows = patch.startWithWindows;
  if (patch && typeof patch.closeToTray === 'boolean') next.closeToTray = patch.closeToTray;
  try {
    const file = path.join(app.getPath('userData'), SETTINGS_FILE);
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify(next, null, 2), 'utf8');
  } catch (e) {
    log('Saving settings failed', e);
    return { ok: false, error: 'Could not save the setting: ' + e.message, settings: readSettings() };
  }
  applyStartup(next);
  return { ok: true, settings: next };
}

/** Start with Windows: the portable exe registers its own path, the installed app its exe. */
function applyStartup(settings) {
  if (!app.isPackaged) return;
  try {
    const exe = process.env.PORTABLE_EXECUTABLE_FILE || process.execPath;
    app.setLoginItemSettings({ openAtLogin: settings.startWithWindows, path: exe, args: ['--hidden'] });
  } catch (e) {
    log('Start-with-Windows change failed', e);
  }
}

function showWindow() {
  if (!mainWindow) { createWindow(); return; }
  if (mainWindow.isMinimized()) mainWindow.restore();
  mainWindow.show();
  mainWindow.focus();
}

function createTray() {
  try {
    tray = new Tray(nativeImage.createFromDataURL(TRAY_PNG));
    tray.setToolTip('Kavach Desktop — alerts stay on while it runs here');
    tray.setContextMenu(Menu.buildFromTemplate([
      { label: 'Open Kavach Desktop', click: showWindow },
      { type: 'separator' },
      { label: 'Quit', click: () => { quitting = true; app.quit(); } }
    ]));
    tray.on('click', showWindow);
  } catch (e) {
    log('Tray icon failed', e);
    tray = null;
  }
}

function releaseDate() {
  try {
    return formatReleaseDate(fs.statSync(app.getAppPath()).mtimeMs);
  } catch (e) {
    log('Release date unavailable', e);
    return '';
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

  // Close to tray (Settings → Start-up) keeps the alerts coming; Quit is in the tray menu.
  win.on('close', (e) => {
    if (!quitting && tray && readSettings().closeToTray) {
      e.preventDefault();
      win.hide();
    }
  });
  win.on('closed', () => { if (mainWindow === win) mainWindow = null; });
  mainWindow = win;

  win.loadFile(path.join(__dirname, 'renderer', 'index.html'));
  if (process.argv.includes('--hidden') && tray) win.hide();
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
  app.on('second-instance', showWindow);
  app.on('before-quit', () => { quitting = true; });
  app.setAppUserModelId('com.krishna.kavach.desktop'); // Windows toasts need it

  app.whenReady().then(() => {
    Menu.setApplicationMenu(null);
    identifyTileRequests();
    // KAVACH_EMULATOR (development builds only) points the app at local Firebase emulators for testing.
    ipcMain.handle('config:get', () => ({
      ...readConfig(),
      emulator: !app.isPackaged && process.env.KAVACH_EMULATOR ? String(process.env.KAVACH_EMULATOR) : null
    }));
    ipcMain.handle('config:save', (_e, text) => saveConfig(text));
    ipcMain.handle('config:clear', () => clearConfig());
    ipcMain.handle('app:version', () => app.getVersion());
    ipcMain.handle('update:check', () => updater.check());
    ipcMain.handle('update:apply', (e) =>
      updater.apply((text) => { if (!e.sender.isDestroyed()) e.sender.send('update:status', String(text)); }));
    ipcMain.handle('update:versions', () => updater.listVersions());
    ipcMain.handle('update:applyVersion', (e, tag) =>
      updater.applyVersion(tag, (text) => { if (!e.sender.isDestroyed()) e.sender.send('update:status', String(text)); }));
    ipcMain.handle('settings:get', () => readSettings());
    ipcMain.handle('settings:set', (_e, patch) => writeSettings(patch));
    ipcMain.handle('app:about', () => ({
      version: app.getVersion(),
      releaseDate: releaseDate(),
      os: os.type() + ' ' + os.release() + ' (' + os.arch() + ')'
    }));
    ipcMain.handle('app:openExternal', (_e, url) => {
      if (!isAllowedExternal(String(url))) return { ok: false, error: 'That link is not allowed.' };
      return shell.openExternal(String(url)).then(() => ({ ok: true }), (err) => ({ ok: false, error: err.message }));
    });
    ipcMain.handle('app:show', () => showWindow());
    createTray();
    applyStartup(readSettings());
    createWindow();
  });

  app.on('window-all-closed', () => { if (!tray || quitting) app.quit(); });
}
