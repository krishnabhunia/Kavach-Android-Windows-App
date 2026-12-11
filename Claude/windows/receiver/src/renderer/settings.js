// Kavach Desktop — the Settings panel (right-hand side). Named groups, all
// folded, one open at a time; About Us is last and always open.
// Every value shown is written with textContent, never as HTML.

import { batteryText, ago } from '../shared/format.js';
import { displayName, mailtoUrl } from '../shared/settings.js';
import { compareVersions } from '../shared/update.js';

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
}

export function openSettings(group) {
  $('settingsPanel').hidden = false;
  $('firebaseProject').textContent = api && api.projectId() ? 'Connected to project: ' + api.projectId() : '';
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
  if (key === 'updates' && !versionsLoaded) loadVersions();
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

// ---------- Updates: check now, other versions ----------

function setupUpdates() {
  $('updCheckButton').addEventListener('click', async () => {
    $('updCheckStatus').textContent = 'Checking…';
    const r = await window.kavach.checkUpdate().catch((e) => ({ error: String(e) }));
    if (r.error) $('updCheckStatus').textContent = r.error;
    else if (r.available) {
      $('updCheckStatus').textContent = 'Version ' + r.version + ' is available — use "Update to v' + r.version + '" at the top.';
      $('updateButton').textContent = 'Update to v' + r.version;
      $('updateButton').hidden = false;
      $('accUpdatesTitle').textContent = 'Updates · ' + r.version + ' available';
    } else $('updCheckStatus').textContent = 'You have the latest version.';
  });
  window.kavach.onUpdateStatus((text) => { $('versionStatus').textContent = text; });
}

async function loadVersions() {
  versionsLoaded = true;
  $('versionStatus').textContent = 'Loading versions…';
  const r = await window.kavach.listVersions().catch((e) => ({ versions: [], error: String(e) }));
  $('updInstalled').textContent = 'Installed: Kavach Desktop ' + (r.current || '') + (r.kind ? ' · ' + r.kind : '');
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
  if (newest && compareVersions(newest, r.current) > 0) $('accUpdatesTitle').textContent = 'Updates · ' + newest + ' available';
}

// ---------- About Us ----------

async function setupAbout() {
  let info = { version: '', releaseDate: '', os: '' };
  try { info = await window.kavach.about(); } catch (e) { console.error('[KavachDesktop] about', e); }
  $('aboutVersion').textContent = 'Kavach Desktop · ' + info.version;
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
