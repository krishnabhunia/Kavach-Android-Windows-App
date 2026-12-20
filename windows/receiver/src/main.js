'use strict';

// Kavach Desktop — Electron main process.
// Owns the window, the Firebase web-config file and the tile-request headers.

const { app, BrowserWindow, ipcMain, Menu, Tray, nativeImage, session, shell, clipboard } = require('electron');
const os = require('os');
const fs = require('fs');
const path = require('path');
const { parseFirebaseConfig } = require('./shared/config.js');
const updater = require('./updater.js');
const { isAllowedExternal, releaseDateFromBuildInfo } = require('./shared/settings.js');

const CONFIG_FILE = 'firebase-config.json';
// Written by 'Use a different Firebase project': skip config files outside the
// app's data folder until a new config is saved, so the reset really resets.
const REPO_URL = 'https://github.com/krishnabhunia/kavach-android-windows-app';
const SETTINGS_FILE = 'desktop-settings.json';
const CLIP_TABLE_MAX = 2000000; // characters; the Calls table (at most 200 rows) is far below this
// Kavach shield, 32x32 PNG (tray icon).
const TRAY_PNG = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAA90lEQVR4XtWX3Q3CMAyEC2IK2AWGgjFgKNiFrgHqQyXXxOez3Urke6qaxHf+SaUOQ+8cz/dPJYdd5jASHV+3UMzQ5ki2rBHXQETUApkxDawhrGkZWRjYQtSryj4zhJL381oKccielsLz8+nyCIcLGfCyleusGcqAJ9yCrUp5BqosDLAfjypS578qYMEOlIY510cFtqSfCjD9lLD7fyqAriIbFO3T8ZstqJiIiE+YM4BMZLDiwSG0DllZWu9RMtDABGsiIw5bIPFMZMVpAwj2Zli4LZiJDiW7nzaA5kHDiqda4AX31jWhCnjtiIqnKmCZyIivQvVn5gupAmmnu1o8gwAAAABJRU5ErkJggg==';

let mainWindow = null;
let tray = null;
let quitting = false;

function log(...args) {
  console.error('[KavachDesktop]', ...args);
}

/**
 * The Firebase config is baked into the build (firebase-config.json next to the
 * app). There is no per-PC config and no way to change the project — Kavach
 * Desktop always uses the one project it was built for. CI writes the real file
 * from the KAVACH_DESKTOP_CONFIG secret; a dev build reads the repo's copy.
 */
function readConfig() {
  const file = path.join(app.getAppPath(), CONFIG_FILE);
  try {
    if (!fs.existsSync(file)) {
      log('Bundled Firebase config missing at', file);
      return { config: null, source: null };
    }
    const parsed = parseFirebaseConfig(fs.readFileSync(file, 'utf8'));
    if (parsed.ok) return { config: parsed.config, source: file };
    log('Bundled Firebase config is invalid', parsed.error);
  } catch (e) {
    log('Could not read bundled config', e);
  }
  return { config: null, source: null };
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

// The day this build was made (build-info.json, written by "npm run dist").
// A development run has no such file and shows no date, rather than a wrong one.
function releaseDate() {
  try {
    const raw = fs.readFileSync(path.join(__dirname, 'shared', 'build-info.json'), 'utf8');
    return releaseDateFromBuildInfo(JSON.parse(raw));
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
    ipcMain.handle('app:version', () => app.getVersion());
    // Copy a short string (an OTP) to the clipboard, from the renderer's copy button.
    ipcMain.handle('clip:write', (_e, text) => { clipboard.writeText(String(text)); return true; });
    // Copy the visible Calls table: plain text for Notepad and chats, and the same as an
    // HTML table, which Excel takes first (cells stay text, so "+91..." keeps its plus).
    ipcMain.handle('clip:writeTable', (_e, table) => {
      const text = String((table && table.text) || '');
      const html = String((table && table.html) || '');
      if (!text || text.length > CLIP_TABLE_MAX || html.length > CLIP_TABLE_MAX) return false;
      clipboard.write({ text, html });
      return true;
    });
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
