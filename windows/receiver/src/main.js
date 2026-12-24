'use strict';

// Kavach Desktop — Electron main process (Windows and macOS: one code for both).
// Owns the window, the Firebase web-config file and the tile-request headers.
// What macOS does differently (its menu, the menu-bar icon, opening at login,
// replacing the app on an update) is in mac.js.

const { app, BrowserWindow, ipcMain, Menu, Tray, nativeImage, session, shell, clipboard, powerMonitor } = require('electron');
const os = require('os');
const fs = require('fs');
const path = require('path');
const { parseFirebaseConfig } = require('./shared/config.js');
const updater = require('./updater.js');
const mac = require('./mac.js');
const { buildLabel, channelOf } = require('./shared/update.js');
const { isAllowedExternal, releaseDateFromBuildInfo } = require('./shared/settings.js');

const CONFIG_FILE = 'firebase-config.json';
// Written by 'Use a different Firebase project': skip config files outside the
// app's data folder until a new config is saved, so the reset really resets.
const REPO_URL = 'https://github.com/krishnabhunia/kavach-android-windows-app';
const SETTINGS_FILE = 'desktop-settings.json';
const CLIP_TABLE_MAX = 2000000; // characters; the Calls table (at most 200 rows) is far below this
// Kavach shield, 32x32 PNG (tray icon).
const TRAY_PNG = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAA90lEQVR4XtWX3Q3CMAyEC2IK2AWGgjFgKNiFrgHqQyXXxOez3Urke6qaxHf+SaUOQ+8cz/dPJYdd5jASHV+3UMzQ5ki2rBHXQETUApkxDawhrGkZWRjYQtSryj4zhJL381oKccielsLz8+nyCIcLGfCyleusGcqAJ9yCrUp5BqosDLAfjypS578qYMEOlIY510cFtqSfCjD9lLD7fyqAriIbFO3T8ZstqJiIiE+YM4BMZLDiwSG0DllZWu9RMtDABGsiIw5bIPFMZMVpAwj2Zli4LZiJDiW7nzaA5kHDiqda4AX31jWhCnjtiIqnKmCZyIivQvVn5gupAmmnu1o8gwAAAABJRU5ErkJggg==';

const isMac = mac.isMac;

let mainWindow = null;
let tray = null;
let quitting = false;
let dockClicks = false;   // Mac: true once the app has finished starting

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
  // autoUpdate: Settings → Updates → "Update automatically", ticked from the first start.
  const defaults = { startWithWindows: false, closeToTray: true, autoUpdate: true };
  try {
    const file = path.join(app.getPath('userData'), SETTINGS_FILE);
    if (!fs.existsSync(file)) return defaults;
    const v = JSON.parse(fs.readFileSync(file, 'utf8'));
    return {
      startWithWindows: typeof v.startWithWindows === 'boolean' ? v.startWithWindows : defaults.startWithWindows,
      closeToTray: typeof v.closeToTray === 'boolean' ? v.closeToTray : defaults.closeToTray,
      autoUpdate: typeof v.autoUpdate === 'boolean' ? v.autoUpdate : defaults.autoUpdate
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
  if (patch && typeof patch.autoUpdate === 'boolean') next.autoUpdate = patch.autoUpdate;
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

/**
 * Start with Windows: the portable exe registers its own path, the installed app its exe.
 * On the Mac the same setting is "Open Kavach Desktop at login" (a launch agent, see mac.js).
 */
function applyStartup(settings) {
  if (!app.isPackaged) return;
  if (isMac) {
    try { mac.setOpenAtLogin(settings.startWithWindows); } catch (e) { log('Open-at-login change failed', e); }
    return;
  }
  try {
    const exe = process.env.PORTABLE_EXECUTABLE_FILE || process.execPath;
    app.setLoginItemSettings({ openAtLogin: settings.startWithWindows, path: exe, args: ['--hidden'] });
  } catch (e) {
    log('Start-with-Windows change failed', e);
  }
}

// ---------- "Update automatically": one check a day, install when the window is idle ----------

const AUTO_TICK_MS = 5 * 60 * 1000;
let blurredAt = 0;   // when the window last lost the focus (0 while it has it)

function windowUse() {
  const win = mainWindow;
  let idleSeconds = 0;
  try { idleSeconds = powerMonitor.getSystemIdleTime(); } catch (e) { log('Idle time unavailable', e); }
  return {
    hidden: !win || !win.isVisible(),
    minimized: !!win && win.isMinimized(),
    idleSeconds,
    unfocusedSeconds: blurredAt ? Math.floor((Date.now() - blurredAt) / 1000) : 0
  };
}

function tellUpdateChanged() {
  if (mainWindow && !mainWindow.webContents.isDestroyed()) mainWindow.webContents.send('update:changed');
}

async function autoUpdateTick() {
  try {
    const now = () => ({ auto: readSettings().autoUpdate === true, window: windowUse() });
    const changed = await updater.autoTick({ ...now(), live: now });
    if (changed) tellUpdateChanged();
  } catch (e) {
    log('Automatic update step failed', e);
  }
}

function showWindow() {
  if (!mainWindow) { createWindow(); return; }
  if (mainWindow.isMinimized()) mainWindow.restore();
  mainWindow.show();
  mainWindow.focus();
}

/** Settings from the Mac menu (⌘,) or "About Kavach Desktop": show the window, then open the panel. */
function openSettingsPanel(group) {
  showWindow();
  const win = mainWindow;
  if (!win || win.webContents.isDestroyed()) return;
  const send = () => { if (!win.webContents.isDestroyed()) win.webContents.send('ui:openSettings', group || ''); };
  if (win.webContents.isLoading()) win.webContents.once('did-finish-load', send);
  else send();
}

// The tray icon of Windows; on the Mac the same icon and menu sit in the menu bar.
function createTray() {
  try {
    tray = new Tray(isMac ? mac.menuBarImage() : nativeImage.createFromDataURL(TRAY_PNG));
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

// The exact build (build-info.json): "1.24.0" for a full release, "1.24.0-beta.412" for a pull-request build.
function buildInfo() {
  let info = null;
  try {
    info = JSON.parse(fs.readFileSync(path.join(__dirname, 'shared', 'build-info.json'), 'utf8'));
  } catch (e) {
    if (app.isPackaged) log('Build label unavailable', e);
  }
  const label = buildLabel(info, app.getVersion());
  return { label, channel: channelOf(label) };
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1180,
    height: 780,
    minWidth: 860,
    minHeight: 560,
    // The one place, with Settings › Updates, that shows this app's own version: the build's full
    // name on a test build (1.24.0-beta.95), the bare number on a release.
    title: 'Kavach Desktop ' + buildInfo().label,
    backgroundColor: '#ffffff',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false
    }
  });

  // The page's own <title> ("Kavach Desktop") would replace the title above once it loads.
  win.on('page-title-updated', (e) => e.preventDefault());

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

  // Close to tray (Settings → Start-up; "keep running in the menu bar" on the Mac) keeps the
  // alerts coming; Quit is in the tray menu, and on the Mac also ⌘Q.
  win.on('close', (e) => {
    if (!quitting && tray && readSettings().closeToTray) {
      e.preventDefault();
      win.hide();
    }
  });
  win.on('closed', () => { if (mainWindow === win) mainWindow = null; });
  // "Update automatically" installs only while nobody uses the window.
  win.on('blur', () => { blurredAt = Date.now(); });
  win.on('focus', () => { blurredAt = 0; });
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

  // The Mac way to come back: a click on the Dock icon opens the window again. macOS also sends
  // 'activate' while the app is starting; that one is ignored, or "open at login" would never start hidden.
  app.on('activate', (_e, hasVisibleWindows) => { if (dockClicks && !hasVisibleWindows) showWindow(); });

  app.whenReady().then(() => {
    // Windows has no menu. The Mac needs one: Settings (⌘,), Quit (⌘Q) and the Edit shortcuts live there.
    Menu.setApplicationMenu(isMac
      ? Menu.buildFromTemplate(mac.menuTemplate({ settings: openSettingsPanel, quit: () => { quitting = true; app.quit(); } }))
      : null);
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
    ipcMain.handle('update:check', async () => {
      const r = await updater.check();
      // With the box ticked a found version goes straight to the background download.
      if (r.available && readSettings().autoUpdate) setTimeout(autoUpdateTick, 0);
      return r;
    });
    ipcMain.handle('update:state', () => ({ ...updater.state(readSettings().autoUpdate), build: buildInfo() }));
    ipcMain.handle('update:apply', (e) =>
      updater.apply((text) => { if (!e.sender.isDestroyed()) e.sender.send('update:status', String(text)); }));
    ipcMain.handle('update:versions', () => updater.listVersions());
    ipcMain.handle('update:applyVersion', (e, tag) =>
      updater.applyVersion(tag, (text) => { if (!e.sender.isDestroyed()) e.sender.send('update:status', String(text)); }));
    ipcMain.handle('settings:get', () => readSettings());
    ipcMain.handle('settings:set', (_e, patch) => {
      const r = writeSettings(patch);
      if (patch && typeof patch.autoUpdate === 'boolean') { tellUpdateChanged(); if (patch.autoUpdate) setTimeout(autoUpdateTick, 0); }
      return r;
    });
    ipcMain.handle('app:about', () => ({
      version: buildInfo().label,   // goes into the feedback mail, so a report names the exact build
      releaseDate: releaseDate(),
      os: isMac ? mac.systemName() : os.type() + ' ' + os.release() + ' (' + os.arch() + ')'
    }));
    ipcMain.handle('app:openExternal', (_e, url) => {
      if (!isAllowedExternal(String(url))) return { ok: false, error: 'That link is not allowed.' };
      return shell.openExternal(String(url)).then(() => ({ ok: true }), (err) => ({ ok: false, error: err.message }));
    });
    ipcMain.handle('app:show', () => showWindow());
    createTray();
    applyStartup(readSettings());
    updater.noteInstalled();
    createWindow();
    setTimeout(() => { dockClicks = true; }, 5000);
    setTimeout(autoUpdateTick, 20 * 1000);
    setInterval(autoUpdateTick, AUTO_TICK_MS);
  });

  app.on('window-all-closed', () => { if (!tray || quitting) app.quit(); });
}
