// Kavach Desktop — the Settings panel (right-hand side). Named groups, all
// folded, one open at a time; About Us is last and always open.
// Every value shown is written with textContent, never as HTML.

import { batteryText, ago } from '../shared/format.js';
import { displayName, mailtoUrl } from '../shared/settings.js';
import { compareVersions } from '../shared/update.js';
import { kidLine, kidDetail, stamp } from '../shared/kid.js';

const $ = (id) => document.getElementById(id);
let api = null;
let openKey = null;
let renaming = null;          // childId being renamed
let versionsLoaded = false;

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

function tsMillis(v) {
  return v && typeof v.toMillis === 'function' ? v.toMillis() : null;
}

export function setupSettings(pageApi) {
  api = pageApi;
  $('settingsButton').addEventListener('click', () => openSettings(null));
  $('settingsClose').addEventListener('click', closeSettings);
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && !$('settingsPanel').hidden) closeSettings(); });
  document.querySelectorAll('#settingsPanel .acc').forEach((sec) => {
    sec.querySelector('.acc-head').addEventListener('click', () => toggleGroup(sec.dataset.key));
  });
  $('addAccountButton').addEventListener('click', () => { closeSettings(); api.startAddAccount(); });
  setupNotifications();
  setupStartup();
  setupUpdates();
  setupAbout();
  renderAccountsUi();
  renderChildrenUi();
  applyMacWording();
  // The Mac menu: Settings… (⌘,) and About Kavach Desktop open this panel.
  if (window.kavach.onOpenSettings) window.kavach.onOpenSettings((group) => {
    if (group !== 'about') { openSettings(group || null); return; }
    openSettings(null);
    const about = document.querySelector('#settingsPanel .about-strip');
    if (about) about.scrollIntoView({ block: 'start' });
  });
}

/** True in Kavach Desktop for the Mac. The app is the same; only these words differ. */
function onMac() {
  return window.kavach.platform === 'darwin';
}

/** macOS has a menu bar where Windows has a tray, and "open at login" where Windows has "start with Windows". */
function applyMacWording() {
  if (!onMac()) return;
  $('accNotifyTitle').textContent = 'Notifications · Mac alerts';
  $('nRunsHint').textContent = 'Alerts come while Kavach Desktop runs (also when its window is closed). macOS asks once to allow notifications.';
  $('sStartLabel').textContent = 'Open Kavach Desktop at login';
  $('sCloseLabel').textContent = 'Keep running in the menu bar when the window is closed';
  $('sQuitHint').textContent = 'Quit from the menu-bar icon\'s menu, or with ⌘Q.';
}

export function openSettings(group) {
  $('settingsPanel').hidden = false;
  renderAccountsUi();
  renderChildrenUi();
  if (group) setOpen(group);
}

function closeSettings() {
  $('settingsPanel').hidden = true;
  renaming = null;
}

function toggleGroup(key) {
  setOpen(openKey === key ? null : key);
}

function setOpen(key) {
  openKey = key;
  document.querySelectorAll('#settingsPanel .acc').forEach((sec) => sec.classList.toggle('open', sec.dataset.key === key));
  if (key === 'updates' && !versionsLoaded && !$('updManual').hidden) loadVersions();
}

// ---------- Accounts ----------

export function renderAccountsUi() {
  if (!api) return;
  const accounts = api.accounts();
  $('accAccountsTitle').textContent = 'Accounts · ' + accounts.length + ' signed in';
  const rows = accounts.map((a) => {
    const li = el('li');
    const av = el('span', 'av', (a.email || '?').slice(0, 1).toUpperCase());
    const text = el('div', 'grow');
    text.append(el('div', 't1', a.email || a.uid), el('div', 't2', 'Email'));
    li.append(av, text);
    if (a.key === api.shownKey()) {
      li.append(el('span', 'badge', '✓ active'));
    } else {
      const sw = el('button', null, 'Switch');
      sw.addEventListener('click', () => { api.switchTo(a.key); renderAccountsUi(); });
      li.append(sw);
    }
    const out = el('button', null, 'Sign out');
    out.addEventListener('click', () => {
      if (window.confirm('Sign out ' + (a.email || 'this account') + ' on this PC?')) api.signOutAccount(a.key);
    });
    li.append(out);
    return li;
  });
  $('accountList').replaceChildren(...rows);
}

// ---------- Children & devices ----------

export function renderChildrenUi() {
  if (!api) return;
  const devices = api.devices();
  $('accChildrenTitle').textContent = 'Children & devices · ' + devices.length;
  const now = Date.now();
  const rows = devices.map((d) => {
    const li = el('li');
    const name = displayName(d.data, d.childId);
    li.append(el('span', 'av', name.slice(0, 1).toUpperCase()));
    const text = el('div', 'grow');
    if (renaming === d.childId) {
      const input = el('input');
      input.value = name;
      input.maxLength = 40;
      const save = el('button', 'primary', 'Save');
      const cancel = el('button', null, 'Cancel');
      const msg = el('div', 't2');
      const doSave = async () => {
        save.disabled = true;
        try {
          await api.renameDevice(d.childId, input.value);
          renaming = null;
          renderChildrenUi();
        } catch (e) {
          msg.textContent = e && e.code ? api.describe('Rename', e) : String(e.message || e);
          save.disabled = false;
        }
      };
      save.addEventListener('click', doSave);
      input.addEventListener('keydown', (e) => { if (e.key === 'Enter') doSave(); });
      cancel.addEventListener('click', () => { renaming = null; renderChildrenUi(); });
      text.append(input, msg);
      li.append(text, save, cancel);
      setTimeout(() => input.focus(), 0);
      return li;
    }
    const model = d.data.alias && d.data.name ? ' — ' + d.data.name : '';
    const seen = tsMillis(d.data.lastSeen);
    text.append(
      el('div', 't1', name + model),
      el('div', 't2', 'Seen ' + ago(seen, now) + ' · ' + batteryText(d.data.battery))
    );
    // The exact Kavach Kid on that phone: only its version, red when it is not the latest.
    const newestKid = api.newestKid ? api.newestKid() : null;
    const ver = el('div', 'kid-line');
    ver.append(...kidLineNodes(kidLine(d.data, newestKid)));
    text.append(ver);
    const detail = kidDetail(d.data, stamp(tsMillis(d.data.appUpdatedAt)), newestKid);
    if (detail) text.append(el('div', 't2', detail));
    const rn = el('button', null, 'Rename');
    rn.addEventListener('click', () => { renaming = d.childId; renderChildrenUi(); });
    const rm = el('button', null, 'Remove');
    rm.addEventListener('click', () => api.openRemoveSheet(d.childId));
    li.append(text, rn, rm);
    return li;
  });
  $('childList').replaceChildren(...rows);
}

// ---------- Notifications ----------

function setupNotifications() {
  const map = { nSms: 'sms', nMissed: 'missed', nBattery: 'battery', nSilent: 'silent' };
  const prefs = api.notifyPrefs();
  Object.entries(map).forEach(([id, key]) => {
    $(id).checked = !!prefs[key];
    $(id).addEventListener('change', () => api.setNotifyPrefs({ [key]: $(id).checked }));
  });
}

// ---------- Start-up ----------

async function setupStartup() {
  try {
    const s = await window.kavach.getSettings();
    $('sStartWithWindows').checked = !!s.startWithWindows;
    $('sCloseToTray').checked = !!s.closeToTray;
  } catch (e) {
    console.error('[KavachDesktop] settings', e);
  }
  const save = async (patch, box) => {
    const r = await window.kavach.setSettings(patch).catch((e) => ({ ok: false, error: String(e) }));
    if (!r.ok) {
      box.checked = !box.checked;
      window.alert(r.error || 'Could not save the setting.');
    }
  };
  $('sStartWithWindows').addEventListener('change', (e) => save({ startWithWindows: e.target.checked }, e.target));
  $('sCloseToTray').addEventListener('change', (e) => save({ closeToTray: e.target.checked }, e.target));
}

// ---------- Updates: the "Update automatically" tick box, check now, other versions ----------

/** The node of a Kavach Kid version line: red when the Kid is not the latest, the default colour otherwise. */
export function kidLineNodes(line) {
  if (!line || !line.text) return [];
  if (line.kind !== 'behind') return [document.createTextNode(line.text)];
  const node = el('span', 'kid-behind', line.text);
  if (line.tip) node.title = line.tip;
  return [node];
}

function lastCheckedText(ms, now) {
  const then = new Date(ms);
  const today = new Date(now);
  const sameDay = then.getFullYear() === today.getFullYear() && then.getMonth() === today.getMonth() && then.getDate() === today.getDate();
  return sameDay ? 'today, ' + stamp(ms).split(', ')[1] : stamp(ms);
}

function setupUpdates() {
  $('updAuto').addEventListener('change', async (e) => {
    const box = e.target;
    const r = await window.kavach.setSettings({ autoUpdate: box.checked }).catch((err) => ({ ok: false, error: String(err) }));
    if (!r.ok) {
      box.checked = !box.checked;
      window.alert(r.error || 'Could not save the setting.');
      return;
    }
    $('updCheckStatus').textContent = '';
    if (api.refreshUpdate) api.refreshUpdate();
  });
  $('updCheckButton').addEventListener('click', async () => {
    $('updCheckStatus').textContent = 'Checking…';
    const r = await window.kavach.checkUpdate().catch((e) => ({ error: String(e) }));
    if (api.refreshUpdate) await api.refreshUpdate();
    const u = api.updateInfo ? api.updateInfo() : null;
    if (r.error) $('updCheckStatus').textContent = r.error;
    else if (!r.available) $('updCheckStatus').textContent = 'You have the latest version.';
    else if (u && u.auto && !u.needsAdmin && !u.needsManual) $('updCheckStatus').textContent = 'Version ' + r.version + ' found. It installs by itself when the window is idle.';
    else $('updCheckStatus').textContent = 'Version ' + r.version + ' is available — use "Update to v' + r.version + '" at the top.';
  });
  window.kavach.onUpdateStatus((text) => { $('versionStatus').textContent = text; });
}

/** Draws Settings → Updates from the main process's update state ([u], see updater.js state()). */
export function renderUpdatesUi(u) {
  if (!u) return;
  const label = u.build && u.build.label ? u.build.label : u.current;
  const channel = u.build && u.build.channel ? u.build.channel : 'Release';
  $('updInstalled').textContent = 'Kavach Desktop ' + label + ' · ' + channel + (u.kind ? ' · ' + u.kind : '');
  $('updAuto').checked = !!u.auto;
  let kind = 'ok';
  let title;
  const lines = [];
  if (!u.auto) {
    kind = 'off';
    title = 'Automatic updates are off';
    lines.push('Nothing is checked or installed by itself. Update or downgrade by hand below.');
  } else if (u.available && u.needsAdmin) {
    kind = 'tap';
    title = 'Kavach Desktop ' + u.available + ' is ready';
    lines.push(u.mac
      ? 'Kavach Desktop cannot replace itself where it is now (opened from the disk image, or in a folder you cannot change). Move it to Applications, or use "Update to v' + u.available + '" at the top.'
      : 'Kavach Desktop is installed for all users, so Windows asks for an administrator. Use "Update to v' + u.available + '" at the top.');
  } else if (u.available && u.needsManual) {
    kind = 'tap';
    title = 'Kavach Desktop ' + u.available + ' is ready';   // the note below says why it needs a click
  } else if (u.staged) {
    kind = 'found';
    title = 'Kavach Desktop ' + u.staged + ' is downloaded';
    lines.push('It installs by itself as soon as the window is idle: minimised, ' + (u.mac ? 'closed to the menu bar' : 'in the tray') + ', or not used for 5 minutes.');
  } else if (u.available) {
    kind = 'found';
    title = 'Kavach Desktop ' + u.available + ' found';
    lines.push('It is downloading in the background.');
  } else {
    title = u.lastCheck ? '✓ Up to date' : 'Automatic updates are on';
    lines.push(u.lastCheck ? 'Last checked: ' + lastCheckedText(u.lastCheck, Date.now()) + ' · next check within a day' : 'The first check runs within a minute of starting.');
    const lu = u.lastUpdate;
    if (lu && typeof lu.from === 'string' && typeof lu.to === 'string') lines.push('Last update: ' + lu.from + ' → ' + lu.to + ' on ' + stamp(lu.at));
  }
  if (u.auto && u.note) lines.push(u.note);
  $('updBoxTitle').textContent = title;
  $('updBoxTitle').className = 'upd-title ' + kind;
  $('updBoxLines').textContent = lines.join('\n');
  $('updCheckButton').textContent = u.auto ? 'Check now' : 'Check for updates';
  $('updLocked').hidden = !u.auto;
  $('updManual').hidden = !!u.auto;
  const state = u.auto ? 'automatic' : (u.available ? u.available + ' available' : 'manual');
  $('accUpdatesTitle').textContent = 'Updates · ' + state;
  // Updating or downgrading by hand is only for the unticked box.
  if (!u.auto && openKey === 'updates' && !versionsLoaded) loadVersions();
}

async function loadVersions() {
  versionsLoaded = true;
  $('versionStatus').textContent = 'Loading versions…';
  const r = await window.kavach.listVersions().catch((e) => ({ versions: [], error: String(e) }));
  $('versionStatus').textContent = r.error || (r.versions.length ? '' : 'No versions published yet.');
  if (r.error) versionsLoaded = false; // try again next time the group opens
  const newest = r.versions.length ? r.versions[0].version : null;
  const rows = r.versions.map((v) => {
    const li = el('li');
    const text = el('div', 'grow');
    const date = v.publishedAt ? v.publishedAt.slice(0, 10) : '';
    text.append(el('div', 't1', v.version + (v.version === newest ? ' · latest' : '')), el('div', 't2', date));
    li.append(text);
    const cmp = compareVersions(v.version, r.current);
    if (cmp === 0) {
      li.append(el('span', 'badge', 'installed ✓'));
    } else {
      const label = cmp > 0 ? 'Upgrade' : 'Downgrade';
      const b = el('button', cmp > 0 ? 'primary' : null, label);
      b.addEventListener('click', async () => {
        const note = cmp > 0 ? '' : '\n\nThe older version is installed over this one; your settings and sign-ins are kept.';
        if (!window.confirm(label + ' Kavach Desktop to ' + v.version + '?' + note)) return;
        b.disabled = true;
        const res = await window.kavach.applyVersion(v.tag).catch((e) => ({ ok: false, error: String(e) }));
        if (!res.ok) { $('versionStatus').textContent = res.error || label + ' failed.'; b.disabled = false; }
      });
      li.append(b);
    }
    return li;
  });
  $('versionList').replaceChildren(...rows);
}

// ---------- About Us ----------

async function setupAbout() {
  let info = { version: '', releaseDate: '', os: '' };
  try { info = await window.kavach.about(); } catch (e) { console.error('[KavachDesktop] about', e); }
  $('aboutDate').textContent = info.releaseDate ? 'Released on ' + info.releaseDate : '';
  let type = 'Feedback';
  document.querySelectorAll('#aboutChips .chip-sel').forEach((chip) => {
    chip.addEventListener('click', () => {
      type = chip.dataset.type;
      document.querySelectorAll('#aboutChips .chip-sel').forEach((c) => c.classList.toggle('on', c === chip));
    });
  });
  const open = async (url) => {
    const r = await window.kavach.openExternal(url).catch((e) => ({ ok: false, error: String(e) }));
    if (!r.ok) window.alert('Could not open it (' + (r.error || 'unknown') + '). Email: kri.subsc@gmail.com');
  };
  $('aboutLinkedIn').addEventListener('click', () => open('https://www.linkedin.com/in/krishnabhunia/'));
  $('aboutFacebook').addEventListener('click', () => open('https://www.facebook.com/kdbhunia/'));
  $('aboutSend').addEventListener('click', () => {
    const now = new Date();
    const when = now.toLocaleString('en-GB', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' }) +
      ' (' + Intl.DateTimeFormat().resolvedOptions().timeZone + ')';
    open(mailtoUrl({ appName: 'Kavach Desktop', version: info.version, type, when, os: info.os }));
  });
}
