// Kavach Desktop — renderer. Bundled by esbuild into build/app.js.
// Live SMS, calls, battery and Locate now for the parent's paired children.
// Several parent accounts can be signed in at once (one Firebase app each);
// one is shown, alerts come from all of them.
// Every value from Firestore is written with textContent, never as HTML.

import 'leaflet/dist/leaflet.css';
import L from 'leaflet';
import { initializeApp, deleteApp } from 'firebase/app';
import {
  initializeAuth,
  indexedDBLocalPersistence,
  browserLocalPersistence,
  onAuthStateChanged,
  connectAuthEmulator,
  signInWithEmailAndPassword,
  createUserWithEmailAndPassword,
  sendPasswordResetEmail,
  signOut
} from 'firebase/auth';
import {
  getFirestore,
  connectFirestoreEmulator,
  collection,
  doc,
  query,
  where,
  orderBy,
  limit,
  onSnapshot,
  setDoc,
  addDoc,
  deleteDoc,
  serverTimestamp,
  getDocsFromServer,
  getDocFromServer,
  writeBatch,
  documentId
} from 'firebase/firestore';
import { MERGE_COLLECTIONS, planMerges, sameRecord } from '../shared/merge.js';
import { detectCodes } from '../shared/otp.js';
import { groupByDay } from '../shared/daygroups.js';
import { normalizeNumber } from '../shared/phone.js';
import {
  COLUMNS as CALL_COLUMNS, COLUMN_LABELS as CALL_COLUMN_LABELS, MIN_WIDTH, MAX_WIDTH,
  callKind, filterCalls, clampWidth, keepWidth, parseWidths, serializeWidths, minTableWidth, tableCopy, copyMessage
} from '../shared/callstable.js';
import { buildMapModel, mapReadout } from '../shared/mapmodel.js';
import { drawModel } from './mapdraw.js';
import {
  PRESETS as TRACK_PRESETS, DEFAULT_INTERVAL_SEC, MIN_KID_VERSION as TRACK_MIN_KID_VERSION,
  durationLabel, trackStatusText, isActive as trackActive, isPendingExpired, effectiveStatus, needsPendingHint
} from '../shared/track.js';
import { kidLine, trackHint } from '../shared/kid.js';
import { newestKnown } from '../shared/update.js';
import {
  generatePairingCode,
  smsDirection,
  groupThreads,
  threadSnippet,
  callLabel,
  counterpart,
  callDuration,
  formatTime,
  ago,
  batteryText,
  locateStatus
} from '../shared/format.js';
import {
  displayName,
  cleanAlias,
  isRemoveConfirmed,
  upsertAccount,
  removeAccount,
  parseAccounts
} from '../shared/settings.js';
import { setupSettings, renderAccountsUi, renderChildrenUi, renderUpdatesUi, kidLineNodes, openSettings } from './settings.js';
import { createAlerts } from './alerts.js';

const SMS_LIMIT = 500;
const CALL_LIMIT = 200;
const CALL_WIDTHS_KEY = 'kavach.calls.colWidths'; // this PC only
const LOCATION_LIMIT = 20;
// One tracking session's own points (24 h at one a minute is 1440); read by
// cmdId alone, so the single-field index serves it and no new index is needed.
const TRAIL_LIMIT = 2000;
const MAX_CODE_ATTEMPTS = 3;
const LOCATE_HINT_AFTER_MS = 60_000;
// Firestore rules allow 20 document lookups per batch and the merge-copy rule
// needs 3 per write (new record, old record, old document): at most 6 writes.
const MERGE_BATCH = 6;
const MERGE_PAGE = 50;
const MERGE_RETRY_MS = 30_000;
const DEFAULT_KEY = '[DEFAULT]';
// Removing a device: small batches keep every batch well inside Firestore's
// 20 rule look-ups per batch, whatever the rules cache.
const REMOVE_PAGE = 200;
const REMOVE_BATCH = 10;
const REMOVE_COLLECTIONS = ['sms', 'calls', 'locations', 'commands'];

const $ = (id) => document.getElementById(id);

const state = {
  config: null,
  slots: new Map(),     // account key -> { key, app, auth, db, user, ready }
  accounts: [],         // [{ key, email, uid }] signed-in accounts, remembered on this PC
  activeKey: null,      // account chosen to be shown
  shownKey: null,       // account whose home is on screen
  addingKey: null,      // slot being signed in from "Add account"
  auth: null,           // the shown account's auth / db / user
  db: null,
  user: null,
  devices: [],
  childId: null,
  activeCode: null,
  pairedCountAtCode: 0,
  unsub: { devices: null, sms: null, calls: null, locations: null, command: null, track: null, trail: null },
  track: { cmdId: null, status: null, durationMin: 60, requestedAt: null, seen: new Set(), points: new Map(), joined: new Map() },
  map: null,
  mapLayer: null,
  lastLatestKey: null,
  locateRequestedAt: null,
  locateGen: 0,
  smsMessages: [],      // latest SMS snapshot, newest first
  calls: [],            // latest calls snapshot, newest first
  contacts: new Map(),  // normalised number -> contact name (from the child's phone)
  showDistance: true,   // Location: show the distance-from-previous + path total
  callsQuery: '',       // Calls search text
  callsKind: 'all',     // Single active quick filter
  callsWidths: null,    // Calls column widths set by the user ({ srno: px, ... }); null = default layout
  callsView: [],        // Full cell values of calls in expanded groups
  smsQuery: '',         // SMS search text (both views)
  openGroups: { calls: new Map(), smsAll: new Map(), threads: new Map() }, // bucket -> open?
  smsMode: 'threads',   // 'threads' (Conversations) or 'all'
  openThread: null,     // key of the conversation shown on the right
  convoScrollPending: false, // scroll to the newest message once the SMS tab is visible
  convoAtBottom: true,      // was the reader at the newest message (measured while visible)
  merge: { running: false, gen: 0, retryAt: 0, retryTimer: null, blocked: new Set() }
};

// ---------- small helpers ----------

function log(...args) {
  console.error('[KavachDesktop]', ...args);
}

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

// ---------- day-group helpers (Calls & SMS) ----------

// A day group is open when the user opened it, or by default only for "Today".
function isGroupOpen(which, bucket) {
  const map = state.openGroups[which];
  return map.has(bucket) ? map.get(bucket) : bucket === 'Today';
}

function toggleGroup(which, bucket, rerender) {
  const map = state.openGroups[which];
  map.set(bucket, !isGroupOpen(which, bucket));
  rerender();
}

function groupHeader(which, bucket, count, rerender, { cell } = {}) {
  const open = isGroupOpen(which, bucket);
  const label = (open ? '▾ ' : '▸ ') + bucket + ' (' + count + ')';
  const activate = () => toggleGroup(which, bucket, rerender);
  const onKey = (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); activate(); } };
  // The focusable, keyboard-operable element (td for the table, li for lists).
  const focusTarget = cell ? el('td', 'grp-cell', label) : el('li', 'grp-row', label);
  focusTarget.tabIndex = 0;
  focusTarget.setAttribute('role', 'button');
  focusTarget.setAttribute('aria-expanded', String(open));
  focusTarget.addEventListener('click', activate);
  focusTarget.addEventListener('keydown', onKey);
  if (cell) {
    focusTarget.colSpan = cell;
    const tr = el('tr', 'grp-row');
    tr.append(focusTarget);
    return tr;
  }
  return focusTarget;
}

function matchesQuery(q, ...fields) {
  if (!q) return true;
  const needle = q.trim().toLowerCase();
  if (!needle) return true;
  return fields.some((f) => String(f || '').toLowerCase().includes(needle));
}

function show(id, visible) {
  $(id).hidden = !visible;
}

// Fill `container` with an SMS body. Every code-like token (OTP, reference,
// application/registration number — digits or alphanumeric) is wrapped in a
// chip with its own copy button; a message can carry several. Text is only ever
// set via text nodes / textContent, never as HTML.
function renderMessageBody(container, body) {
  const text = body || '';
  const hits = detectCodes(text);
  if (!hits.length) {
    container.append(document.createTextNode(text));
    return;
  }
  let cursor = 0;
  for (const hit of hits) {
    if (hit.start > cursor) container.append(document.createTextNode(text.slice(cursor, hit.start)));
    const chip = el('span', 'otp-chip');
    chip.append(el('span', 'otp-code', hit.code));
    const btn = el('button', 'otp-copy', '📋');
    btn.type = 'button';
    btn.title = 'Copy code';
    btn.setAttribute('aria-label', 'Copy code ' + hit.code);
    btn.addEventListener('click', (e) => { e.stopPropagation(); copyCode(hit.code); });
    chip.append(btn);
    container.append(chip);
    cursor = hit.end;
  }
  if (cursor < text.length) container.append(document.createTextNode(text.slice(cursor)));
}

let otpToastTimer = null;
function showToast(message) {
  const t = $('otpToast');
  if (!t) return;
  t.textContent = message;
  t.hidden = false;
  if (otpToastTimer) clearTimeout(otpToastTimer);
  otpToastTimer = setTimeout(() => { t.hidden = true; }, 2500);
}

async function copyCode(code) {
  try {
    await window.kavach.copyText(code);
    showToast('✓ Copied ' + code);
  } catch {
    showToast('Could not copy');
  }
}

function showError(msg) {
  $('errorText').textContent = msg;
  show('errorText', true);
}

function clearError() {
  show('errorText', false);
}

function describe(what, e) {
  log(what + ' failed', e);
  const code = (e && e.code) || '';
  let reason = (e && e.message) || String(e);
  if (code === 'permission-denied') reason = 'permission denied by Firestore rules';
  else if (code === 'unavailable' || code === 'auth/network-request-failed') reason = 'no internet connection';
  else if (code === 'auth/invalid-credential' || code === 'auth/wrong-password') reason = 'wrong email or password';
  else if (code === 'auth/email-already-in-use') reason = 'an account with this email already exists — use Sign in';
  else if (code === 'auth/weak-password') reason = 'password must be at least 6 characters';
  else if (code === 'auth/operation-not-allowed') reason = 'Email/Password sign-in is not enabled in the Firebase console';
  return what + ' failed: ' + reason;
}

function cryptoRandomInt(n) {
  const buf = new Uint32Array(1);
  // Rejection sampling keeps every character equally likely.
  const max = Math.floor(0x100000000 / n) * n;
  do { crypto.getRandomValues(buf); } while (buf[0] >= max);
  return buf[0] % n;
}

function tsMillis(value) {
  return value && typeof value.toMillis === 'function' ? value.toMillis() : null;
}

function stop(key) {
  const fn = state.unsub[key];
  if (fn) {
    try { fn(); } catch (e) { log('unsubscribe ' + key, e); }
  }
  state.unsub[key] = null;
}

function stopAll() {
  Object.keys(state.unsub).forEach(stop);
  state.merge.gen++; // stops a running duplicate merge at its next step
}

function storeGet(key) {
  try { return window.localStorage.getItem(key); } catch (_) { return null; }
}

function storeSet(key, value) {
  try {
    if (value === null) window.localStorage.removeItem(key);
    else window.localStorage.setItem(key, value);
  } catch (e) { log('localStorage', e); }
}

// ---------- updates ----------

// What the main process knows about updates (Settings → Updates and the top bar). With
// "Update automatically" ticked the main process checks once a day and installs by itself;
// the top-right "Update to x.y.z" button is the by-hand way, shown only when the box is
// unticked or a silent install is not possible (installed for all users, or refused on this PC).
let updateInfo = null;

function setupUpdates() {
  if (!window.kavach.checkUpdate) return;
  window.kavach.onUpdateStatus((text) => showUpdateStatus(text));
  $('updateButton').addEventListener('click', async () => {
    $('updateButton').disabled = true;
    const r = await window.kavach.applyUpdate().catch((e) => ({ ok: false, error: String(e) }));
    if (!r.ok) {
      showUpdateStatus(r.error || 'Update failed.');
      $('updateButton').disabled = false;
    }
  });
  if (window.kavach.onUpdateChanged) window.kavach.onUpdateChanged(() => { refreshUpdate(); });
  refreshUpdate();
}

async function refreshUpdate() {
  try {
    updateInfo = await window.kavach.updateState();
    const version = updateInfo.available;
    const byHand = !updateInfo.auto || updateInfo.needsAdmin || updateInfo.needsManual;
    $('updateButton').textContent = version && byHand ? 'Update to v' + version : '';
    show('updateButton', !!(version && byHand));
    renderUpdatesUi(updateInfo);
    renderDeviceInfo();
    renderChildrenUi();
  } catch (e) {
    log('Update state', e);
  }
}

/** The newest full release this app knows of, to say whether a child's Kavach Kid is up to date. */
function newestKid() {
  if (!updateInfo) return null;
  // A beta build of this app does not prove that its version was released.
  const own = updateInfo.build && updateInfo.build.channel === 'Release' ? updateInfo.current : null;
  return newestKnown(own, updateInfo.latest);
}

function showUpdateStatus(text) {
  $('updateStatus').textContent = text;
  show('updateStatus', !!text);
}

// ---------- start-up ----------

async function start() {
  try {
    $('version').textContent = await window.kavach.version();
  } catch (e) { log('version', e); }

  wireUi();
  setupUpdates();

  let result;
  try {
    result = await window.kavach.getConfig();
  } catch (e) {
    showError(describe('Reading the Firebase config', e));
    result = { config: null };
  }
  if (!result.config) {
    // The config is baked into the build; a missing/invalid one is a broken build.
    showError('This build has no Firebase configuration. Please reinstall Kavach Desktop from an official build.');
    return;
  }
  state.emulator = result.emulator || null;
  initFirebase(result.config);
}

function initFirebase(config) {
  state.config = config;
  state.accounts = parseAccounts(storeGet('kavach.accounts'));
  state.activeKey = storeGet('kavach.activeAccount');
  try {
    openSlot(DEFAULT_KEY);
    state.accounts.filter((a) => a.key !== DEFAULT_KEY).forEach((a) => openSlot(a.key));
  } catch (e) {
    showError(describe('Starting Firebase', e));
    return;
  }
  setupSettings(settingsApi());
}

/** One Firebase app per signed-in account; its sign-in is kept on this PC. */
function openSlot(key) {
  const app = key === DEFAULT_KEY ? initializeApp(state.config) : initializeApp(state.config, key);
  // No popup/redirect resolver: email + password only, so no auth iframe.
  const auth = initializeAuth(app, { persistence: [indexedDBLocalPersistence, browserLocalPersistence] });
  const db = getFirestore(app);
  if (state.emulator) {
    // Development only (main process sets it for unpackaged runs with KAVACH_EMULATOR).
    connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
    connectFirestoreEmulator(db, '127.0.0.1', 8080);
  }
  const slot = { key, app, auth, db, user: null, ready: false, closing: false, stopAuth: null };
  state.slots.set(key, slot);
  slot.stopAuth = onAuthStateChanged(auth, (user) => onSlotAuth(slot, user));
  return slot;
}

async function closeSlot(slot, doSignOut) {
  slot.closing = true;
  try { if (slot.stopAuth) slot.stopAuth(); } catch (e) { log('stop auth', e); }
  if (doSignOut) { try { await signOut(slot.auth); } catch (e) { log('slot sign-out', e); } }
  state.slots.delete(slot.key);
  alerts.sync();
  if (slot.key !== DEFAULT_KEY) { try { await deleteApp(slot.app); } catch (e) { log('deleteApp', e); } }
}

function saveAccounts() {
  storeSet('kavach.accounts', JSON.stringify(state.accounts));
  storeSet('kavach.activeAccount', state.activeKey);
}

function onSlotAuth(slot, user) {
  if (slot.closing) return;
  slot.ready = true;
  slot.user = user;
  if (user) {
    const twin = state.accounts.find((a) => a.uid === user.uid && a.key !== slot.key);
    if (twin && state.addingKey === slot.key) {
      // That account is already signed in here: keep the existing one.
      state.addingKey = null;
      if (slot.key === DEFAULT_KEY) signOut(slot.auth).catch((e) => log('twin sign-out', e));
      else closeSlot(slot, true);
      state.activeKey = twin.key;
      saveAccounts();
      decide();
      showInfo(user.email + ' is already signed in — switched to it.');
      return;
    }
    state.accounts = upsertAccount(state.accounts, { key: slot.key, email: user.email || '', uid: user.uid });
    if (state.addingKey === slot.key) { state.addingKey = null; state.activeKey = slot.key; }
    saveAccounts();
  } else if (state.accounts.some((a) => a.key === slot.key)) {
    // Signed out here or elsewhere (e.g. password changed): forget it.
    state.accounts = removeAccount(state.accounts, slot.key);
    saveAccounts();
    if (slot.key !== DEFAULT_KEY && state.addingKey !== slot.key) closeSlot(slot, false);
  }
  alerts.sync();
  decide();
}

function signedInSlot(key) {
  const slot = state.slots.get(key);
  return slot && slot.ready && slot.user ? slot : null;
}

/** Shows the right screen for the current accounts. */
function decide() {
  renderAccountsUi();
  if (state.addingKey) return; // the "Add account" form is open
  const pick = state.accounts.find((a) => a.key === state.activeKey && signedInSlot(a.key)) ||
    state.accounts.find((a) => signedInSlot(a.key));
  if (pick) {
    if (state.shownKey !== pick.key) switchTo(pick.key);
    return;
  }
  const waiting = [...state.slots.values()].some((sl) => !sl.ready);
  if (!waiting && state.shownKey !== '(auth)') showAuth();
}

function switchTo(key) {
  const slot = signedInSlot(key);
  if (!slot) return;
  if (state.shownKey && state.shownKey !== key) retireCode();
  state.activeKey = key;
  saveAccounts();
  state.shownKey = key;
  state.auth = slot.auth;
  state.db = slot.db;
  state.user = slot.user;
  showHome();
}

function showView(name) {
  show('authView', name === 'auth');
  show('homeView', name === 'home');
  show('accountChip', name === 'home');
  show('settingsButton', true);
  if (name !== 'home') show('accountMenu', false);
}

// ---------- UI wiring ----------

function wireUi() {
  $('signInButton').addEventListener('click', () => authenticate(false));
  $('createButton').addEventListener('click', () => authenticate(true));
  $('forgotButton').addEventListener('click', sendReset);
  $('cancelAddButton').addEventListener('click', cancelAddAccount);
  $('passwordInput').addEventListener('keydown', (e) => { if (e.key === 'Enter') authenticate(false); });
  $('pairButton').addEventListener('click', () => newPairingCode(1));
  $('accountChip').addEventListener('click', (e) => { e.stopPropagation(); toggleAccountMenu(); });
  document.addEventListener('click', () => show('accountMenu', false));
  $('removeInput').addEventListener('input', () => {
    $('removeConfirm').disabled = !isRemoveConfirmed($('removeInput').value, removeName);
  });
  $('removeCancel').addEventListener('click', closeRemoveSheet);
  $('removeConfirm').addEventListener('click', confirmRemove);
  $('deviceSelect').addEventListener('change', (e) => selectChild(e.target.value));
  $('locateButton').addEventListener('click', locateNow);
  $('distanceToggle').addEventListener('change', (e) => {
    state.showDistance = e.target.checked;
    renderMapAndReadout();
  });
  const sel = $('trackDuration');
  sel.replaceChildren(...TRACK_PRESETS.map((p) => {
    const o = document.createElement('option');
    o.value = String(p.min);
    o.textContent = p.label;
    if (p.min === 60) o.selected = true;
    return o;
  }));
  $('trackButton').addEventListener('click', toggleTrack);
  $('smsModeThreads').addEventListener('click', () => setSmsMode('threads'));
  $('smsModeAll').addEventListener('click', () => setSmsMode('all'));
  $('smsSearch').addEventListener('input', (e) => { state.smsQuery = e.target.value; renderSmsViews(); });
  setupCallsTable();
  $('convoBody').addEventListener('scroll', () => {
    if (!$('panel-sms').hidden) state.convoAtBottom = isConvoAtBottom();
  });

  document.querySelectorAll('.tab').forEach((tab) => {
    // An error belongs to the tab it happened on; it must not follow the parent to another tab.
    tab.addEventListener('click', () => { clearError(); selectTab(tab.dataset.tab); });
  });

  // Keep "5 min ago" style labels fresh.
  setInterval(() => { renderDeviceInfo(); renderLocateHint(); checkTrackPending(); }, 30_000);
}

// ---------- auth ----------

function authSlot() {
  return state.slots.get(state.addingKey || DEFAULT_KEY);
}

async function authenticate(create) {
  clearError();
  showInfo('');
  const email = $('emailInput').value.trim();
  const password = $('passwordInput').value;
  if (!email || !password) { showError('Enter your email and password.'); return; }
  const slot = authSlot();
  if (!slot) { showError('Sign-in is not ready yet — try again in a moment.'); return; }
  $('signInButton').disabled = true;
  $('createButton').disabled = true;
  try {
    if (create) await createUserWithEmailAndPassword(slot.auth, email, password);
    else await signInWithEmailAndPassword(slot.auth, email, password);
    // onSlotAuth remembers the account and shows it.
  } catch (e) {
    showError(describe(create ? 'Create account' : 'Sign-in', e));
  } finally {
    $('signInButton').disabled = false;
    $('createButton').disabled = false;
  }
}

async function sendReset() {
  clearError();
  const email = $('emailInput').value.trim();
  if (!email) { showError('Type your email first, then click "Forgot password?".'); return; }
  const slot = authSlot();
  if (!slot) return;
  try {
    await sendPasswordResetEmail(slot.auth, email);
    showInfo('Password reset email sent to ' + email + '.');
  } catch (e) {
    showError(describe('Password reset', e));
  }
}

function showInfo(text) {
  $('authInfo').textContent = text;
  show('authInfo', !!text);
}

/** Settings → Accounts → Add account: a fresh Firebase app signs in beside the others. */
function startAddAccount() {
  if (state.addingKey) return;
  const defaultFree = !signedInSlot(DEFAULT_KEY);
  const key = defaultFree ? DEFAULT_KEY : 'acct-' + Date.now().toString(36) + cryptoRandomInt(1e6).toString(36);
  if (!state.slots.has(key)) {
    try { openSlot(key); } catch (e) { showError(describe('Adding an account', e)); return; }
  }
  state.addingKey = key;
  showAuthForm(true);
}

function cancelAddAccount() {
  const key = state.addingKey;
  state.addingKey = null;
  const slot = key && state.slots.get(key);
  if (slot && key !== DEFAULT_KEY && !slot.user) closeSlot(slot, false);
  state.shownKey = null;
  decide();
}

/** Signs one account out on this PC (only from Settings → Accounts). */
async function signOutAccount(key) {
  const slot = state.slots.get(key);
  if (!slot) return;
  if (state.shownKey === key) {
    retireCode(); // remote delete runs in the background; never blocks sign-out
    stopAll();
    resetAccountUi();
    state.shownKey = null;
  }
  state.accounts = removeAccount(state.accounts, key);
  if (state.activeKey === key) state.activeKey = null;
  saveAccounts();
  if (key === DEFAULT_KEY) {
    try { await signOut(slot.auth); } catch (e) { showError(describe('Sign-out', e)); }
    alerts.sync();
    decide();
  } else {
    await closeSlot(slot, true);
    decide();
  }
}

function toggleAccountMenu() {
  const menu = $('accountMenu');
  if (!menu.hidden) { show('accountMenu', false); return; }
  const items = state.accounts.filter((a) => signedInSlot(a.key)).map((a) => {
    const b = el('button');
    b.append(el('span', a.key === state.shownKey ? 'tick' : null, a.key === state.shownKey ? '✓ ' : '   '), document.createTextNode(a.email || a.uid));
    b.addEventListener('click', () => { show('accountMenu', false); if (a.key !== state.shownKey) switchTo(a.key); });
    return b;
  });
  const manage = el('button', null, 'Manage accounts…');
  manage.addEventListener('click', () => { show('accountMenu', false); openSettings('accounts'); });
  menu.replaceChildren(...items, manage);
  show('accountMenu', true);
}

/** Drops everything shown for the previous account before another can see it. */
function resetAccountUi() {
  state.devices = [];
  state.childId = null;
  state.locateGen++;
  $('deviceSelect').replaceChildren();
  show('pairCode', false);
  show('emptyDevices', false);
  clearFeeds();
  renderDeviceInfo();
  renderChildrenUi();
}

function showAuth() {
  stopAll();
  resetAccountUi();
  clearError();
  state.shownKey = '(auth)';
  state.auth = null;
  state.db = null;
  state.user = null;
  showAuthForm(false);
}

function showAuthForm(adding) {
  showInfo('');
  $('passwordInput').value = '';
  $('emailInput').value = '';
  $('authTitle').textContent = adding ? 'Add another account' : 'Sign in';
  $('authHint').textContent = adding
    ? 'Sign in with another parent account. You can switch between accounts from the top bar.'
    : 'Use the same parent account as on the phone apps.';
  show('cancelAddButton', adding && state.accounts.some((a) => signedInSlot(a.key)));
  showView('auth');
}

function showHome() {
  stopAll();
  resetAccountUi();
  clearError();
  showView('home');
  $('accountChip').textContent = (state.user.email || 'Account') + ' ▾';
  state.activeCode = storeGet(codeKey('activeCode'));
  state.pairedCountAtCode = Number(storeGet(codeKey('pairedCountAtCode')) || 0);
  renderPairCode();
  stop('devices');
  const q = query(collection(state.db, 'devices'), where('ownerUid', '==', state.user.uid));
  state.unsub.devices = onSnapshot(q, onDevices, (e) => showError(describe('Loading devices', e)));
}

// ---------- devices + pairing ----------

function onDevices(snap) {
  clearError();
  const list = snap.docs.map((d) => ({ childId: d.id, data: d.data() }))
    .sort((a, b) => displayName(a.data, a.childId).localeCompare(displayName(b.data, b.childId)));

  if (state.activeCode && list.length > state.pairedCountAtCode) {
    // A new child used the code: retire it so it cannot bind another device.
    retireCode();
    $('pairCode').textContent = 'Child phone paired.';
    show('pairCode', true);
  }

  state.devices = list;
  maybeMergeDuplicates(list);
  const select = $('deviceSelect');
  select.replaceChildren(...list.map((d) => {
    const opt = el('option', null, displayName(d.data, d.childId));
    opt.value = d.childId;
    return opt;
  }));

  show('emptyDevices', list.length === 0);
  if (list.length === 0) {
    state.childId = null;
    ['sms', 'calls', 'locations', 'command'].forEach(stop);
    clearFeeds();
    renderDeviceInfo();
    renderChildrenUi();
    return;
  }
  const wanted = state.pendingChild || state.childId;
  state.pendingChild = null;
  const keep = list.some((d) => d.childId === wanted) ? wanted : list[0].childId;
  select.value = keep;
  selectChild(keep);
  renderDeviceInfo();
  renderChildrenUi();
}

// ---------- duplicate pairing merge ----------

/**
 * The same phone paired again gets a new device record. Move the old record's
 * history into the newest one and delete the old record (see merge.js for how
 * duplicates are recognised). Runs by itself; safe to interrupt and re-run.
 */
function maybeMergeDuplicates(list) {
  const m = state.merge;
  if (m.running || !state.user || !state.db) return;
  if (Date.now() < m.retryAt) {
    clearTimeout(m.retryTimer);
    m.retryTimer = setTimeout(() => maybeMergeDuplicates(state.devices), m.retryAt - Date.now() + 500);
    return;
  }
  const plan = planMerges(list.map((d) => ({
    id: d.childId,
    hwId: d.data.hwId || null,
    name: d.data.name || '',
    pairedAt: tsMillis(d.data.pairedAt),
    lastSeen: tsMillis(d.data.lastSeen)
  }))).filter((p) => !m.blocked.has(p.from + '>' + p.into));
  if (plan.length === 0) { if (m.blocked.size === 0) setMergeStatus(''); return; }
  m.running = true;
  const gen = m.gen;
  const uid = state.user && state.user.uid;
  let merged = 0;
  let failedStep = null;
  (async () => {
    for (const step of plan) {
      failedStep = step;
      if (gen !== state.merge.gen || !state.user || state.user.uid !== uid) return;
      const into = list.find((d) => d.childId === step.into);
      const name = into ? displayName(into.data, into.childId) : 'the child phone';
      setMergeStatus('Merging an older pairing of ' + name + ' into the current one…');
      if (await mergeDevice(step.from, step.into, () => gen === state.merge.gen)) merged++;
    }
    setMergeStatus('');
  })().then(() => {
    // Pairings that arrived while this merge ran were ignored (running): plan again.
    // Only after real work, so a stale list (old record already gone) cannot loop.
    if (merged > 0 && gen === state.merge.gen) setTimeout(() => maybeMergeDuplicates(state.devices), 0);
  }, (e) => {
    log('Duplicate merge failed', e);
    if (e && e.conflict && failedStep) {
      // Not something a retry fixes: leave this pair alone for this session.
      state.merge.blocked.add(failedStep.from + '>' + failedStep.into);
      setMergeStatus('Merging an older pairing stopped: ' + e.message);
      if (gen === state.merge.gen) setTimeout(() => maybeMergeDuplicates(state.devices), 0); // other pairs
      return;
    }
    state.merge.retryAt = Date.now() + MERGE_RETRY_MS;
    setMergeStatus(describe('Merging an older pairing', e) + ' Will retry in 30 s.');
    clearTimeout(state.merge.retryTimer);
    state.merge.retryTimer = setTimeout(() => { if (gen === state.merge.gen) maybeMergeDuplicates(state.devices); }, MERGE_RETRY_MS + 500);
  }).finally(() => { state.merge.running = false; });
}

function setMergeStatus(text) {
  $('mergeStatus').textContent = text;
  show('mergeStatus', !!text);
}

/**
 * Cross-client safety (Family and Desktop may both be merging): the source is
 * marked mergedInto first, and after every copied page the target is re-read.
 * If the target is gone or is itself being merged away, the page is NOT
 * deleted from the source - it stays there and is copied to the right record
 * on the next run - so no history can end up under a deleted record.
 */
async function assertTargetStays(into) {
  const t = await getDocFromServer(doc(state.db, 'devices', into));
  if (!t.exists() || t.data().mergedInto) {
    throw new Error('the newest pairing changed while merging; will re-check');
  }
}

class MergeConflict extends Error {
  constructor(n) {
    super(n + ' record(s) under the new pairing differ from the old ones, so the older pairing was kept as it is.');
    this.conflict = true;
  }
}

/** Returns false when there was nothing to do (the old record is already gone). */
async function mergeDevice(from, into, alive) {
  let source;
  try {
    source = await getDocFromServer(doc(state.db, 'devices', from));
  } catch (e) {
    // The read rule checks the record's own ownerUid, so a deleted record reads as permission-denied.
    if (e && e.code === 'permission-denied') return false;
    throw e;
  }
  if (!source.exists()) return false;
  await assertTargetStays(into);
  await setDoc(doc(state.db, 'devices', from), { mergedInto: into }, { merge: true });
  for (const coll of MERGE_COLLECTIONS) {
    const src = collection(state.db, 'devices', from, coll);
    const dst = collection(state.db, 'devices', into, coll);
    for (;;) {
      if (!alive()) return false;
      // Server reads only: a cached page could miss records, and the old
      // record is deleted at the end.
      const page = await getDocsFromServer(query(src, orderBy(documentId()), limit(MERGE_PAGE)));
      if (page.empty) break;
      const ids = page.docs.map((d) => d.id);
      const present = new Map();
      for (let i = 0; i < ids.length; i += 30) {
        const found = await getDocsFromServer(query(dst, where(documentId(), 'in', ids.slice(i, i + 30))));
        found.docs.forEach((d) => present.set(d.id, d.data()));
      }
      // An id already under the new pairing counts as moved only if its data is
      // identical; otherwise stop and keep the old history (never delete it in
      // favour of a record that says something else).
      const differing = page.docs.filter((d) => present.has(d.id) && !sameRecord(d.data(), present.get(d.id)));
      if (differing.length) throw new MergeConflict(differing.length);
      const copies = page.docs.filter((d) => !present.has(d.id));
      await commitInBatches(copies, (b, d) => b.set(doc(dst, d.id), { ...d.data(), mergedFrom: from }));
      await assertTargetStays(into);
      await commitInBatches(page.docs, (b, d) => b.delete(d.ref));
    }
  }
  if (!alive()) return false;
  await deleteDoc(doc(state.db, 'devices', from));
  return true;
}

async function commitInBatches(docs, add) {
  const jobs = [];
  for (let i = 0; i < docs.length; i += MERGE_BATCH) {
    const b = writeBatch(state.db);
    docs.slice(i, i + MERGE_BATCH).forEach((d) => add(b, d));
    jobs.push(b.commit());
  }
  await Promise.all(jobs);
}

function currentDevice() {
  return state.devices.find((d) => d.childId === state.childId) || null;
}

function renderDeviceInfo() {
  const d = currentDevice();
  $('batteryChip').textContent = d ? batteryText(d.data.battery) : '';
  show('batteryChip', !!d);
  const seen = d ? tsMillis(d.data.lastSeen) : null;
  $('lastSeen').textContent = d ? 'Last seen ' + ago(seen, Date.now()) : '';
  // Which Kavach Kid the phone runs: the parent cannot open the child's phone to look.
  $('kidVersion').replaceChildren(...(d ? kidLineNodes(kidLine(d.data, newestKid())) : []));
}

function renderPairCode() {
  const box = $('pairCode');
  if (!state.activeCode) { show('pairCode', false); return; }
  box.replaceChildren(
    el('span', null, 'Pairing code: '),
    el('b', null, state.activeCode),
    el('span', 'muted', '   Open Kavach Kid on the child\'s phone, type this code and tap Pair.')
  );
  show('pairCode', true);
}

/**
 * Forgets the active code locally at once and deletes it remotely in the
 * background. Not awaited: offline, Firestore only resolves the delete once the
 * server acknowledges it, and nothing local should wait for that.
 */
/** Pairing-code memory is per account (the code belongs to that parent). */
function codeKey(name) {
  return 'kavach.' + name + '.' + (state.user ? state.user.uid : '');
}

function retireCode() {
  const code = state.activeCode;
  state.activeCode = null;
  storeSet(codeKey('activeCode'), null);
  storeSet(codeKey('pairedCountAtCode'), null);
  if (!code || !state.db) return;
  deleteDoc(doc(state.db, 'pairingCodes', code))
    .catch((e) => log('Pairing code delete failed', e));
}

async function newPairingCode(attempt) {
  clearError();
  $('pairButton').disabled = true;
  if (attempt === 1) retireCode();
  const code = generatePairingCode(cryptoRandomInt);
  // Remember the code before the write so a reload keeps it retire-able.
  state.activeCode = code;
  state.pairedCountAtCode = state.devices.length;
  storeSet(codeKey('activeCode'), code);
  storeSet(codeKey('pairedCountAtCode'), String(state.pairedCountAtCode));
  try {
    await setDoc(doc(state.db, 'pairingCodes', code), {
      ownerUid: state.user.uid,
      createdAt: serverTimestamp()
    });
    renderPairCode();
  } catch (e) {
    // A code owned by someone else is rejected by the rules (it would be an update).
    if (e && e.code === 'permission-denied' && attempt < MAX_CODE_ATTEMPTS) {
      await newPairingCode(attempt + 1);
      return;
    }
    state.activeCode = null;
    storeSet(codeKey('activeCode'), null);
    renderPairCode();
    showError(describe('Pairing code', e));
  } finally {
    $('pairButton').disabled = false;
  }
}

// ---------- feeds ----------

function clearFeeds() {
  $('smsList').replaceChildren();
  $('threadList').replaceChildren();
  $('convoBody').replaceChildren();
  $('convoHead').textContent = '';
  state.smsMessages = [];
  state.calls = [];
  // Search text can include a private name or number. Never carry it across feeds.
  clearCallFilters();
  $('callsScroll').scrollLeft = 0;
  state.contacts = new Map();
  state.openThread = null;
  delete $('convoBody').dataset.key;
  show('smsThreadsView', false);
  show('smsList', false);
  $('smsEmpty').textContent = '';
  $('callsEmpty').textContent = '';
  $('lastFix').textContent = '';
  $('locateStatus').textContent = '';
  $('distanceReadout').textContent = '';
  stop('track');
  stop('trail');
  state.track = { cmdId: null, status: null, durationMin: state.track.durationMin, requestedAt: null, seen: new Set(), points: new Map(), joined: new Map() };
  updateTrackStatus();
  state.locateRequestedAt = null;
  state.lastLatestKey = null;
  lastLocationSnap = null;
  if (state.mapLayer) state.mapLayer.clearLayers();
}

function selectChild(childId) {
  if (!childId || (childId === state.childId && state.unsub.sms)) return;
  state.childId = childId;
  state.locateGen++; // any in-flight Locate for the previous child is ignored
  ['sms', 'calls', 'locations', 'command', 'contacts'].forEach(stop);
  clearFeeds();
  renderDeviceInfo();

  const base = ['devices', childId];
  $('smsEmpty').textContent = 'Loading SMS…';
  state.unsub.sms = onSnapshot(
    query(collection(state.db, ...base, 'sms'), orderBy('ts', 'desc'), limit(SMS_LIMIT)),
    renderSms,
    (e) => showError(describe('Loading SMS', e))
  );

  $('callsEmpty').textContent = 'Loading calls…';
  state.unsub.calls = onSnapshot(
    query(collection(state.db, ...base, 'calls'), orderBy('ts', 'desc'), limit(CALL_LIMIT)),
    renderCalls,
    (e) => showError(describe('Loading calls', e))
  );

  state.unsub.locations = onSnapshot(
    query(collection(state.db, ...base, 'locations'), orderBy('ts', 'desc'), limit(LOCATION_LIMIT)),
    renderLocations,
    (e) => showError(describe('Loading locations', e))
  );

  // Contact names uploaded by the child's phone (optional — ignore errors).
  state.unsub.contacts = onSnapshot(
    doc(state.db, ...base, 'contacts', 'book'),
    (snap) => {
      const data = snap.exists() ? snap.data() : null;
      state.contacts = toContactMap(data && data.names);
      renderCallsView();
      renderSmsViews();
    },
    () => {}
  );

  resumeTrack(childId); // re-bind any track already running for this child
}

// If this child has a track still pending/running (e.g. started earlier or from
// another window), re-bind to it so the UI shows Stop, not Start.
async function resumeTrack(childId) {
  try {
    const snap = await getDocsFromServer(query(
      collection(state.db, 'devices', childId, 'commands'),
      orderBy('requestedAt', 'desc'), limit(10)
    ));
    if (childId !== state.childId || trackActive(state.track.status)) return;
    const d = snap.docs.find((x) => x.get('type') === 'track' && trackActive(x.get('status')));
    if (!d) return;
    // A request the phone never answered is SHOWN as expired once its time has
    // passed (so the button offers Start, not Stop for ever), but it is still
    // watched: if the phone answers late, the real state comes back.
    const durationMin = d.get('durationMin') || 60;
    const requestedAt = tsMillis(d.get('requestedAt'));
    state.track = {
      cmdId: d.id, status: effectiveStatus(d.get('status') || 'running', requestedAt, durationMin, Date.now()),
      durationMin, requestedAt, seen: new Set(), points: new Map(), joined: new Map()
    };
    accumulateTrackPoints();
    updateTrackStatus();
    watchTrack(childId, d.id);
    watchTrail(childId, d.id);
  } catch (e) { /* no requestedAt index / offline — tracking still works, just no auto-rebind */ }
}

// Build a normalised-number -> name map from the uploaded contacts doc.
function toContactMap(names) {
  const map = new Map();
  if (names && typeof names === 'object') {
    for (const [k, v] of Object.entries(names)) {
      const key = normalizeNumber(k);
      if (key && v) map.set(key, String(v));
    }
  }
  return map;
}

// Contact name for a number, or null when there is no match.
function nameFor(number) {
  const key = normalizeNumber(number);
  return (key && state.contacts.get(key)) || null;
}

function renderSms(snap) {
  state.smsMessages = snap.docs.map((d) => {
    const s = d.data();
    return { id: d.id, address: s.address || '', body: s.body || '', type: s.type || '', ts: tsMillis(s.ts) };
  });
  $('smsEmpty').textContent = state.smsMessages.length
    ? ''
    : 'No SMS yet. New messages on the child\'s phone appear here.';
  renderSmsViews();
}

function setSmsMode(mode) {
  state.smsMode = mode;
  $('smsModeThreads').classList.toggle('active', mode === 'threads');
  $('smsModeAll').classList.toggle('active', mode === 'all');
  renderSmsViews();
}

function renderSmsViews() {
  const has = state.smsMessages.length > 0;
  show('smsThreadsView', has && state.smsMode === 'threads');
  show('smsList', has && state.smsMode === 'all');
  if (state.smsMode === 'threads') renderThreads();
  else renderFlatSms();
}

function renderFlatSms() {
  const filtered = state.smsMessages.filter((m) => matchesQuery(state.smsQuery, m.address, nameFor(m.address), m.body));
  const groups = groupByDay(filtered, (m) => m.ts);
  const items = [];
  for (const g of groups) {
    items.push(groupHeader('smsAll', g.bucket, g.items.length, renderFlatSms));
    if (!isGroupOpen('smsAll', g.bucket)) continue;
    for (const m of g.items) {
      const nm = nameFor(m.address);
      const li = el('li');
      const head = el('div', 'head');
      head.append(el('span', 'dir ' + (m.type === 'out' ? 'out' : 'in'), smsDirection(m.type)));
      head.append(el('span', 'addr', nm || counterpart(m.address)));
      if (nm) head.append(el('span', 'addr-num', counterpart(m.address)));
      head.append(el('span', 'time', formatTime(m.ts)));
      const bodyDiv = el('div', 'body');
      renderMessageBody(bodyDiv, m.body);
      li.append(head, bodyDiv);
      items.push(li);
    }
  }
  $('smsList').replaceChildren(...items);
}

function renderThreads() {
  const all = groupThreads(state.smsMessages);
  const threads = all.filter((t) => matchesQuery(state.smsQuery, t.address, nameFor(t.address), ...t.messages.map((m) => m.body)));
  if (!threads.some((t) => t.key === state.openThread)) {
    state.openThread = threads.length ? threads[0].key : null;
  }
  const groups = groupByDay(threads, (t) => t.lastTs);
  const rows = [];
  for (const g of groups) {
    rows.push(groupHeader('threads', g.bucket, g.items.length, renderThreads));
    if (!isGroupOpen('threads', g.bucket)) continue;
    for (const t of g.items) {
      const li = el('li', t.key === state.openThread ? 'active' : null);
      const head = el('div', 't-head');
      const nm = nameFor(t.address);
      head.append(
        el('span', 't-addr', nm || t.address),
        el('span', 't-count', String(t.count)),
        el('span', 't-time', formatTime(t.lastTs))
      );
      li.append(head);
      if (nm) li.append(el('div', 't-num', counterpart(t.address)));
      li.append(el('div', 't-snip', threadSnippet(t.last)));
      li.title = nm ? nm + ' · ' + t.address : t.address;
      li.addEventListener('click', () => { state.openThread = t.key; renderThreads(); });
      rows.push(li);
    }
  }
  $('threadList').replaceChildren(...rows);
  renderConversation(threads.find((t) => t.key === state.openThread) || null);
}

function dayLabel(ms) {
  if (ms === null || ms === undefined) return 'Today';
  return new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric' }).format(new Date(ms));
}

function renderConversation(thread) {
  const body = $('convoBody');
  if (!thread) {
    $('convoHead').textContent = '';
    body.replaceChildren();
    return;
  }
  const sameThread = body.dataset.key === thread.key;
  // A hidden tab measures 0 everywhere, so use what was measured while it was visible.
  const atBottom = $('panel-sms').hidden ? state.convoAtBottom : isConvoAtBottom();
  const cname = nameFor(thread.address);
  const who = cname ? cname + ' · ' + counterpart(thread.address) : thread.address;
  $('convoHead').textContent = who + ' · ' + thread.count + (thread.count === 1 ? ' message' : ' messages');
  const nodes = [];
  let lastDay = null;
  for (const m of thread.messages) {
    const day = dayLabel(m.ts);
    if (day !== lastDay) { nodes.push(el('div', 'day-sep', day)); lastDay = day; }
    const b = el('div', 'bubble ' + (m.type === 'out' ? 'out' : 'in'));
    renderMessageBody(b, m.body);
    b.append(el('span', 'b-time', (m.type === 'out' ? 'Sent · ' : 'Received · ') + formatTime(m.ts)));
    nodes.push(b);
  }
  body.replaceChildren(...nodes);
  body.dataset.key = thread.key;
  // Open at the newest message; keep the reader's place if they scrolled up.
  // A hidden SMS tab has no layout (scrollHeight 0), so scroll when it is shown.
  if (!sameThread || atBottom || state.convoScrollPending) {
    if ($('panel-sms').hidden) state.convoScrollPending = true;
    else { body.scrollTop = body.scrollHeight; state.convoScrollPending = false; state.convoAtBottom = true; }
  }
}

function isConvoAtBottom() {
  const body = $('convoBody');
  return body.scrollHeight - body.scrollTop - body.clientHeight < 40;
}

function renderCalls(snap) {
  state.calls = snap.docs.map((d) => {
    const c = d.data();
    return { type: c.type || '', number: c.number || '', duration: c.duration, ts: tsMillis(c.ts) };
  });
  renderCallsView();
}

function renderCallsView() {
  const filtered = filterCalls(state.calls, state.callsKind, state.callsQuery, nameFor);
  const groups = groupByDay(filtered, (c) => c.ts);
  const rows = [];
  const visible = [];
  for (const g of groups) {
    const heading = groupHeader('calls', g.bucket, g.items.length, renderCallsView, { cell: CALL_COLUMNS.length });
    heading.dataset.bucket = g.bucket;
    rows.push(heading);
    if (!isGroupOpen('calls', g.bucket)) continue;
    g.items.forEach((c, i) => {
      const name = nameFor(c.number);
      const cells = [String(i + 1), callLabel(c.type), name || '–', counterpart(c.number), callDuration(c.duration), formatTime(c.ts)];
      visible.push(cells);
      const tr = el('tr', i % 2 ? 'alternate' : null);
      const type = el('td', 'call-type', cells[1]);
      type.dataset.kind = callKind(c.type);
      const icon = $('callsFilter').querySelector('[data-kind="' + type.dataset.kind + '"] svg');
      type.prepend((icon || $('otherCallIcon').content.firstElementChild).cloneNode(true));
      tr.append(
        el('td', 'muted', cells[0]), type,
        el('td', name ? 'contact-name' : 'muted', cells[2]),
        el('td', null, cells[3]), el('td', null, cells[4]), el('td', null, cells[5])
      );
      // Keep the original, untruncated values available on hover and on the clipboard.
      [...tr.children].forEach((td, n) => { td.title = cells[n]; });
      rows.push(tr);
    });
  }
  const previousFocus = document.activeElement.closest('#callsBody .grp-row')?.dataset.bucket;
  $('callsBody').replaceChildren(...rows);
  if (previousFocus) {
    const group = rows.find((row) => row.dataset.bucket === previousFocus);
    group?.firstElementChild.focus({ preventScroll: true });
  }
  updateCallsCount(visible, filtered.length);
  const collapsed = filtered.length > 0 && !visible.length;
  let empty = '';
  if (!state.calls.length) empty = "No calls yet. Calls on the child's phone appear here.";
  else if (!filtered.length) empty = 'No calls match these filters.';
  else if (collapsed) empty = 'Matching calls are collapsed.';
  $('callsEmpty').textContent = empty;
  $('callsRecover').textContent = collapsed ? 'Expand matching groups' : 'Clear filters';
  show('callsRecover', !!state.calls.length && !visible.length);
}

function updateCallsCount(visible, total) {
  state.callsView = visible;
  const n = visible.length;
  $('callsCopyCount').textContent = String(n);
  $('callsCopy').disabled = !n;
  $('callsCopy').setAttribute('aria-label', 'Copy table, ' + n + (n === 1 ? ' row' : ' rows'));
  const filtered = state.callsKind !== 'all' || state.callsQuery.trim();
  $('callsCount').replaceChildren(el('strong', null, n + ' visible'), ' · ' + total + (filtered ? ' matching' : ' total'));
}

// ---------- Calls: quick filters, column widths, Copy table ----------

function selectCallKind(kind) {
  state.callsKind = kind;
  for (const button of $('callsFilter').querySelectorAll('[data-kind]')) {
    button.setAttribute('aria-pressed', String(button.dataset.kind === kind));
  }
  $('callsScroll').scrollTop = 0;
  renderCallsView();
}

function clearCallFilters() {
  $('callsSearch').value = state.callsQuery = '';
  state.openGroups.calls.clear();
  selectCallKind('all');
}

function setupCallsTable() {
  for (const button of $('callsFilter').querySelectorAll('[data-kind]')) {
    button.addEventListener('click', () => selectCallKind(button.dataset.kind));
  }
  $('callsSearch').addEventListener('input', (e) => {
    state.callsQuery = e.target.value;
    $('callsScroll').scrollTop = 0;
    renderCallsView();
  });
  $('callsRecover').addEventListener('click', () => {
    const groups = $('callsBody').querySelectorAll('.grp-row');
    if (groups.length) {
      for (const group of groups) state.openGroups.calls.set(group.dataset.bucket, true);
      renderCallsView();
    } else {
      clearCallFilters();
    }
    $('callsScroll').scrollTop = 0;
    $('callsSearch').focus();
  });
  $('callsCopy').addEventListener('click', copyCallsTable);
  $('callsResetCols').addEventListener('click', () => {
    setCallWidths(null);
    $('callsScroll').scrollLeft = 0;
    showToast('Column widths reset');
  });
  for (const grip of $('callsTable').querySelectorAll('.col-grip')) {
    grip.title = 'Drag to resize ' + CALL_COLUMN_LABELS[grip.dataset.col] + ' · Double-click to fit';
    grip.setAttribute('aria-valuemin', MIN_WIDTH);
    grip.setAttribute('aria-valuemax', MAX_WIDTH);
    grip.addEventListener('pointerdown', (e) => startColumnDrag(grip, e));
    grip.addEventListener('dblclick', () => fitCallColumn(grip.dataset.col));
    grip.addEventListener('keydown', (e) => nudgeCallColumn(grip.dataset.col, e));
  }
  state.callsWidths = parseWidths(storeGet(CALL_WIDTHS_KEY));
  applyCallWidths();
  new ResizeObserver(() => {
    for (const grip of $('callsTable').querySelectorAll('.col-grip')) {
      const width = grip.parentElement.offsetWidth;
      if (width) {
        grip.setAttribute('aria-valuemin', Math.min(MIN_WIDTH, width));
        grip.setAttribute('aria-valuenow', width);
      }
    }
  }).observe($('callsTable'));
}

async function copyCallsTable() {
  const copy = tableCopy(state.callsView);
  if (!copy.rows) return;
  try {
    const ok = await window.kavach.copyTable({ text: copy.text, html: copy.html });
    showToast(ok ? copyMessage(copy.rows) : 'Could not copy');
  } catch (e) {
    log('copy table', e);
    showToast('Could not copy');
  }
}

// Use the responsive default until the first resize. A fixed total then keeps
// changing one column from silently redistributing width to its neighbours.
function applyCallWidths() {
  const table = $('callsTable');
  const widths = state.callsWidths;
  for (const col of table.querySelectorAll('col')) {
    col.style.width = widths ? widths[col.dataset.col] + 'px' : '';
  }
  table.style.width = widths ? minTableWidth(widths) + 'px' : '';
  table.classList.toggle('sized', !!widths);
}

function setCallWidths(widths) {
  state.callsWidths = widths;
  applyCallWidths();
  storeSet(CALL_WIDTHS_KEY, widths ? serializeWidths(widths) : null);
}

function currentCallWidths() {
  if (state.callsWidths) return { ...state.callsWidths };
  const widths = {};
  for (const th of $('callsTable').querySelectorAll('th')) {
    if (!th.offsetWidth) return null;
    widths[th.dataset.col] = keepWidth(th.offsetWidth);
  }
  return widths;
}

function startColumnDrag(grip, e) {
  if (e.button !== 0 || !e.isPrimary || document.body.classList.contains('col-resizing')) return;
  const widths = currentCallWidths();
  if (!widths) return;
  e.preventDefault();
  const key = grip.dataset.col;
  const guide = $('callsGuide');
  const bounds = $('callsScroll').getBoundingClientRect();
  const original = state.callsWidths;
  grip.setPointerCapture(e.pointerId);
  grip.classList.add('dragging');
  document.body.classList.add('col-resizing');
  const move = (ev) => {
    if (ev.pointerId !== e.pointerId) return;
    const px = clampWidth(widths[key] + ev.clientX - e.clientX, widths[key]);
    state.callsWidths = { ...widths, [key]: px };
    applyCallWidths();
    const edge = grip.parentElement.getBoundingClientRect().right;
    guide.style.left = Math.min(bounds.right - 2, edge - 1) + 'px';
    guide.style.top = bounds.top + 'px';
    guide.style.height = bounds.height + 'px';
    guide.firstElementChild.textContent = px + ' px';
    guide.hidden = false;
  };
  const end = (ev) => {
    if (ev.pointerId !== e.pointerId) return;
    grip.removeEventListener('pointermove', move);
    grip.removeEventListener('pointerup', end);
    grip.removeEventListener('pointercancel', end);
    grip.removeEventListener('lostpointercapture', end);
    grip.classList.remove('dragging');
    document.body.classList.remove('col-resizing');
    guide.hidden = true;
    if (state.callsWidths === original) return;
    if (ev.type === 'pointerup' && state.callsWidths[key] !== widths[key]) {
      setCallWidths(state.callsWidths);
    } else {
      state.callsWidths = original;
      applyCallWidths();
    }
  };
  grip.addEventListener('pointermove', move);
  grip.addEventListener('pointerup', end);
  grip.addEventListener('pointercancel', end);
  grip.addEventListener('lostpointercapture', end);
}

function fitCallColumn(key) {
  const widths = currentCallWidths();
  if (!widths) return;
  const table = $('callsTable');
  const n = CALL_COLUMNS.indexOf(key) + 1;
  const cells = [table.querySelector('th[data-col="' + key + '"]'),
    ...table.querySelectorAll('tbody tr:not(.grp-row) td:nth-child(' + n + ')')];
  const ctx = document.createElement('canvas').getContext('2d');
  let widest = 0;
  for (const cell of cells) {
    const cs = getComputedStyle(cell);
    ctx.font = cs.fontWeight + ' ' + cs.fontSize + ' ' + cs.fontFamily;
    const padding = parseFloat(cs.paddingLeft) + parseFloat(cs.paddingRight);
    const extra = cell.querySelector('svg') ? 24 : cell.tagName === 'TH' ? 10 : 0;
    widest = Math.max(widest, ctx.measureText(cell.textContent).width + padding + extra + 4);
  }
  setCallWidths({ ...widths, [key]: clampWidth(Math.ceil(widest)) });
}

function nudgeCallColumn(key, e) {
  if (e.key === 'Enter') { e.preventDefault(); fitCallColumn(key); return; }
  if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
  const widths = currentCallWidths();
  if (!widths) return;
  e.preventDefault();
  const delta = (e.shiftKey ? 25 : 8) * (e.key === 'ArrowRight' ? 1 : -1);
  setCallWidths({ ...widths, [key]: clampWidth(widths[key] + delta, widths[key]) });
}

// ---------- location + Locate now ----------

function ensureMap() {
  if (state.map) return;
  state.map = L.map('map', { zoomControl: true }).setView([20.59, 78.96], 4);
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '&copy; OpenStreetMap contributors'
  }).addTo(state.map);
  state.mapLayer = L.layerGroup().addTo(state.map);
}

let lastLocationSnap = null;

function renderLocations(snap) {
  lastLocationSnap = snap;
  const fixes = snap.docs.map((d) => ({ id: d.id, ...d.data() }))
    .filter((f) => typeof f.lat === 'number' && typeof f.lng === 'number');

  if (fixes.length === 0) {
    $('lastFix').textContent = 'No location yet. Click "Locate now".';
  } else {
    const latest = fixes[0];
    const when = tsMillis(latest.ts);
    const acc = typeof latest.accuracy === 'number' ? ' · within ' + Math.round(latest.accuracy) + ' m' : '';
    $('lastFix').textContent = 'Last location: ' + formatTime(when) + ' (' + ago(when, Date.now()) + ')' + acc;
    if (state.locateRequestedAt && when && when >= state.locateRequestedAt) {
      $('locateStatus').textContent = locateStatus('done');
      state.locateRequestedAt = null;
    }
  }
  accumulateTrackPoints();
  if (state.track.status) updateTrackStatus(); // refresh the live point count
  renderMapAndReadout();
}

// ---------- map lines (design KL-r1) ----------
// Live tracking joins every point of its session (solid blue, Start -> Stop).
// Locate now draws ONE dashed arc from the last ping to the new fix; the next
// Locate now replaces it. Older fixes are grey pins and are never joined.

function fixOf(d) {
  const f = d.data();
  return {
    id: d.id, lat: f.lat, lng: f.lng, t: tsMillis(f.ts),
    accuracy: typeof f.accuracy === 'number' ? f.accuracy : null,
    cmdId: typeof f.cmdId === 'string' ? f.cmdId : null,
    track: f.track === true
  };
}

function currentSession() {
  if (!state.track.cmdId) return null;
  return {
    cmdId: state.track.cmdId,
    active: trackActive(state.track.status),
    // The session's own points plus any Locate now that joined it while it ran (Q3).
    points: [...(state.track.points || new Map()).values(), ...(state.track.joined || new Map()).values()]
  };
}

function locationModel() {
  let fixes = [];
  try {
    fixes = lastLocationSnap ? lastLocationSnap.docs.map(fixOf) : [];
    return buildMapModel(fixes, currentSession());
  } catch (e) {
    // Never leave the map blank over a bad record: fall back to the feed alone.
    log('map model failed; drawing without the tracking session', e);
    try { return buildMapModel(fixes, null); } catch (e2) { log('map model failed again', e2); return null; }
  }
}

function renderMapAndReadout() {
  const model = locationModel();
  // Keep Locate now fixes that joined the running trail: the trail query reads
  // only the tracking cmdId, and the 20-fix feed soon rolls them out.
  if (model && model.mode === 'track' && model.active && state.track.joined) {
    model.joined.forEach((f) => state.track.joined.set(f.id, f));
  }
  const node = $('distanceReadout');
  if (node) node.textContent = state.showDistance && model ? mapReadout(model, formatTime) : '';
  if (!state.map || !state.mapLayer) return; // drawn when the Location tab is first opened
  state.mapLayer.clearLayers();
  if (!model || !model.latest) return;
  try {
    drawModel(L, state.map, state.mapLayer, model, formatTime);
  } catch (e) {
    log('drawing the location map failed', e);
  }
  const f = model.latest;
  const key = f.id || (f.lat + ',' + f.lng);
  if (state.lastLatestKey !== key) {
    state.lastLatestKey = key;
    state.map.setView([f.lat, f.lng], Math.max(state.map.getZoom(), 15));
  }
}

// The tracking session's own points, so a long session is drawn whole rather
// than capped at the map feed's LOCATION_LIMIT.
function watchTrail(childId, cmdId) {
  stop('trail');
  state.unsub.trail = onSnapshot(
    query(collection(state.db, 'devices', childId, 'locations'), where('cmdId', '==', cmdId), limit(TRAIL_LIMIT)),
    (snap) => {
      if (cmdId !== state.track.cmdId || childId !== state.childId) return;
      const points = new Map();
      snap.docs.forEach((d) => {
        state.track.seen.add(d.id);
        const f = fixOf(d);
        if (typeof f.lat === 'number' && typeof f.lng === 'number') points.set(d.id, f);
      });
      state.track.points = points;
      updateTrackStatus();
      renderMapAndReadout();
    },
    (e) => {
      // Degrade, don't fail: the trail is then drawn from the map feed alone.
      log('reading the tracking session points failed; the trail shows only the latest ' + LOCATION_LIMIT + ' fixes', e);
    }
  );
}

async function locateNow() {
  const childId = state.childId;
  if (!childId) return;
  clearError();
  stop('command');
  const gen = ++state.locateGen;
  const current = () => gen === state.locateGen && childId === state.childId;
  const btn = $('locateButton');
  btn.disabled = true;
  setTimeout(() => { btn.disabled = false; }, 10_000);
  try {
    const ref = await addDoc(collection(state.db, 'devices', childId, 'commands'), {
      type: 'locate',
      status: 'pending',
      requestedAt: serverTimestamp()
    });
    if (!current()) return; // the parent switched child (or signed out) meanwhile
    state.locateRequestedAt = Date.now() - 5_000; // allow for clock skew
    $('locateStatus').textContent = locateStatus('pending');
    state.unsub.command = onSnapshot(ref, (snap) => {
      if (!current()) return;
      const status = snap.get('status');
      if (status && status !== 'pending') {
        $('locateStatus').textContent = locateStatus(status, snap.get('reason'));
        if (status !== 'done') state.locateRequestedAt = null;
      }
    }, (e) => showError(describe('Watching the locate request', e)));
  } catch (e) {
    btn.disabled = false;
    if (current()) showError(describe('Locate now', e));
  }
}

function renderLocateHint() {
  if (!state.locateRequestedAt) return;
  if (Date.now() - state.locateRequestedAt > LOCATE_HINT_AFTER_MS) {
    $('locateStatus').textContent =
      'No answer yet. Kavach Kid answers within seconds in Real-time mode, or within 15 minutes in No-notification mode (or when the phone is next online).';
  }
}

// ---------- continuous tracking ----------

// Accumulate distinct fix ids for the active track across snapshots, so the
// count is not capped by the map feed's limit(LOCATION_LIMIT).
function accumulateTrackPoints() {
  if (!state.track.cmdId || !lastLocationSnap) return;
  lastLocationSnap.docs.forEach((d) => { if (d.get('cmdId') === state.track.cmdId) state.track.seen.add(d.id); });
}

function trackPointCount() {
  return state.track.seen ? state.track.seen.size : 0;
}

function updateTrackStatus() {
  const node = $('trackStatus');
  if (!node) return;
  let text = state.track.status ? trackStatusText(state.track.status, state.track.durationMin, trackPointCount()) : '';
  if (needsPendingHint(state.track.status, state.track.requestedAt, Date.now())) {
    const d = currentDevice();
    text += ' ' + trackHint(d ? d.data : null, TRACK_MIN_KID_VERSION);
  }
  node.textContent = text;
  const active = trackActive(state.track.status);
  $('trackButton').textContent = active ? 'Stop tracking' : 'Start tracking';
  $('trackDuration').disabled = active;
  if (active) showTrackDuration(state.track.durationMin);
}

// The dropdown always shows the duration of the request that is running, also
// when that request was started earlier or from another window.
function showTrackDuration(min) {
  const sel = $('trackDuration');
  const value = String(min);
  if (!min || sel.value === value) return;
  if (!Array.from(sel.options).some((o) => o.value === value)) {
    const o = document.createElement('option');
    o.value = value;
    o.textContent = durationLabel(min);
    sel.append(o);
  }
  sel.value = value;
}

// Every 30 s: an unanswered request gets its hint after a minute, and is shown
// as expired once its own time has passed, so the button returns to "Start
// tracking". The listener is kept: this PC may have been offline and holding a
// stale "pending" while the phone did start, and only the server can say so.
function checkTrackPending() {
  if (state.track.status !== 'pending') return;
  if (isPendingExpired('pending', state.track.requestedAt, state.track.durationMin, Date.now())) {
    state.track.status = 'expired';
    renderMapAndReadout();
  }
  updateTrackStatus();
}

function toggleTrack() {
  if (trackActive(state.track.status)) stopTrack(); else startTrack();
}

async function startTrack() {
  const childId = state.childId;
  if (!childId) return;
  clearError();
  stop('track');
  stop('trail');
  const durationMin = parseInt($('trackDuration').value, 10) || 60;
  try {
    const ref = await addDoc(collection(state.db, 'devices', childId, 'commands'), {
      type: 'track',
      status: 'pending',
      durationMin,
      intervalSec: DEFAULT_INTERVAL_SEC,
      requestedAt: serverTimestamp()
    });
    if (childId !== state.childId) return; // parent switched child meanwhile
    state.track = { cmdId: ref.id, status: 'pending', durationMin, requestedAt: Date.now(), seen: new Set(), points: new Map(), joined: new Map() };
    updateTrackStatus();
    watchTrack(childId, ref.id);
    watchTrail(childId, ref.id);
    renderMapAndReadout();
  } catch (e) {
    showError(describe('Start tracking', e));
  }
}

function watchTrack(childId, cmdId) {
  state.unsub.track = onSnapshot(doc(state.db, 'devices', childId, 'commands', cmdId), (snap) => {
    if (cmdId !== state.track.cmdId) return;
    const server = snap.get('status') || null;
    const asked = tsMillis(snap.get('requestedAt')); // the server's clock, once it has answered
    if (asked) state.track.requestedAt = asked;
    // Show a pending request past its time as expired, yet keep listening for a late answer.
    state.track.status = effectiveStatus(server, state.track.requestedAt, state.track.durationMin, Date.now());
    if (!trackActive(server)) stop('track'); // the server says it is over: window closed / stopped
    updateTrackStatus();
    renderMapAndReadout(); // a finished session gets its Stop marker and trip summary
  }, (e) => showError(describe('Watching the tracking request', e)));
}

async function stopTrack() {
  const childId = state.childId;
  const cmdId = state.track.cmdId;
  if (!childId || !cmdId) return;
  try {
    await setDoc(doc(state.db, 'devices', childId, 'commands', cmdId), { status: 'stop' }, { merge: true });
  } catch (e) {
    if (e && e.code === 'permission-denied') {
      // The rules in Firebase are older than this app: only republishing them helps.
      showError('Stop tracking was refused by the Firebase rules. Publish the latest firestore.rules in the Firebase console '
        + '(Firestore Database › Rules), then press Stop tracking again. Until then the request ends by itself when its time is up.');
    } else {
      showError(describe('Stop tracking', e));
    }
  }
}

// ---------- Children & devices: rename, remove ----------

async function renameDevice(childId, text) {
  const alias = cleanAlias(text);
  if (!alias) throw new Error('A name needs 1 to 40 characters.');
  await setDoc(doc(state.db, 'devices', childId), { alias }, { merge: true });
}

let removeTarget = null;
let removeName = '';

function openRemoveSheet(childId) {
  const d = state.devices.find((x) => x.childId === childId);
  if (!d) return;
  removeTarget = childId;
  removeName = displayName(d.data, childId);
  const model = d.data.name && d.data.alias ? ' (' + d.data.name + ')' : '';
  $('removeTitle').textContent = 'Remove ' + removeName + model + '?';
  $('removeLabel').textContent = 'Type the phone\'s name "' + removeName + '" to confirm';
  $('removeInput').value = '';
  $('removeStatus').textContent = '';
  $('removeConfirm').disabled = true;
  $('removeCancel').disabled = false;
  show('removeSheet', true);
  $('removeInput').focus();
}

function closeRemoveSheet() {
  removeTarget = null;
  show('removeSheet', false);
}

async function confirmRemove() {
  const childId = removeTarget;
  if (!childId || !isRemoveConfirmed($('removeInput').value, removeName)) return;
  $('removeConfirm').disabled = true;
  $('removeCancel').disabled = true;
  $('removeStatus').textContent = 'Removing…';
  try {
    await removeDevice(childId);
    closeRemoveSheet();
  } catch (e) {
    $('removeStatus').textContent = describe('Removing the phone', e) +
      ' Part of its history may already be deleted; try again to finish.';
    $('removeConfirm').disabled = false;
    $('removeCancel').disabled = false;
  }
}

/**
 * Deletes the phone's SMS, calls, locations and Locate requests, then its record.
 * Locate requests are best effort: Firestore rules published before 1.11.0
 * refuse deleting them, and a leftover request under a removed phone can never
 * be read by anyone, so it must not block the removal.
 */
async function removeDevice(childId) {
  const db = state.db;
  for (const coll of REMOVE_COLLECTIONS) {
    try {
      await deleteAll(db, collection(db, 'devices', childId, coll));
    } catch (e) {
      if (coll === 'commands' && e && e.code === 'permission-denied') {
        log('Locate requests not deleted (older Firestore rules); continuing', e);
        continue;
      }
      throw e;
    }
  }
  await deleteDoc(doc(db, 'devices', childId));
}

async function deleteAll(db, coll) {
  for (;;) {
    const page = await getDocsFromServer(query(coll, limit(REMOVE_PAGE)));
    if (page.empty) return;
    const jobs = [];
    for (let i = 0; i < page.docs.length; i += REMOVE_BATCH) {
      const b = writeBatch(db);
      page.docs.slice(i, i + REMOVE_BATCH).forEach((d) => b.delete(d.ref));
      jobs.push(b.commit());
    }
    await Promise.all(jobs);
  }
}

/** What the Settings panel needs from this page. */
function settingsApi() {
  return {
    accounts: () => state.accounts.filter((a) => signedInSlot(a.key)),
    shownKey: () => state.shownKey,
    switchTo,
    signOutAccount,
    startAddAccount,
    devices: () => state.devices,
    newestKid,
    updateInfo: () => updateInfo,
    refreshUpdate,
    childId: () => state.childId,
    renameDevice,
    openRemoveSheet,
    notifyPrefs: () => alerts.prefs(),
    setNotifyPrefs: (p) => alerts.setPrefs(p),
    describe
  };
}

const alerts = createAlerts({
  slots: () => [...state.slots.values()].filter((sl) => sl.ready && sl.user && !sl.closing),
  storeGet,
  storeSet,
  log,
  openChild(key, childId) {
    window.kavach.showWindow();
    if (state.shownKey !== key) switchTo(key);
    if (childId && state.devices.some((d) => d.childId === childId)) {
      $('deviceSelect').value = childId;
      selectChild(childId);
    } else if (childId) {
      state.pendingChild = childId;
    }
  }
});

function selectTab(name) {
  document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t.dataset.tab === name));
  ['sms', 'calls', 'location'].forEach((p) => show('panel-' + p, p === name));
  if (name === 'sms' && state.convoScrollPending) {
    const body = $('convoBody');
    body.scrollTop = body.scrollHeight;
    state.convoScrollPending = false;
    state.convoAtBottom = true;
  }
  if (name === 'location') {
    ensureMap();
    state.map.invalidateSize();
    renderMapAndReadout();
  }
}

start().catch((e) => showError(describe('Starting Kavach Desktop', e)));
