// Kavach Desktop — Windows alerts for every signed-in account: new SMS,
// missed / rejected call, battery below 15%, phone silent for 24 h.
// The first snapshot of each feed is the baseline; only later changes alert.

import { collection, query, where, orderBy, limit, onSnapshot } from 'firebase/firestore';
import { batteryAlert, isSilent, isMissedCall, displayName } from '../shared/settings.js';
import { counterpart } from '../shared/format.js';

const DEFAULT_PREFS = { sms: true, missed: true, battery: true, silent: true };
const SILENT_CHECK_MS = 10 * 60 * 1000;

export function createAlerts({ slots, storeGet, storeSet, log, openChild }) {
  const watched = new Map();   // account key -> { uid, stopDevices, children: Map(childId -> watcher) }
  let prefs = loadPrefs();

  function loadPrefs() {
    try { return { ...DEFAULT_PREFS, ...JSON.parse(storeGet('kavach.notify') || '{}') }; } catch (_) { return { ...DEFAULT_PREFS }; }
  }

  function notify(title, body, key, childId) {
    try {
      const n = new Notification(title, { body: String(body).slice(0, 200), silent: false });
      n.onclick = () => openChild(key, childId);
    } catch (e) {
      log('Notification failed', e);
    }
  }

  function watchChild(slot, childId, data) {
    const w = { name: displayName(data, childId), battery: data.battery || null, lastSeen: null, silentNotified: false, stops: [] };
    const base = ['devices', childId];
    const feed = (coll, onNew) => {
      let first = true;
      let lastId = null;
      w.stops.push(onSnapshot(query(collection(slot.db, ...base, coll), orderBy('ts', 'desc'), limit(1)), (snap) => {
        const d = snap.docs[0];
        if (first) { first = false; lastId = d ? d.id : null; return; }
        if (!d || d.id === lastId || snap.metadata.hasPendingWrites) return;
        lastId = d.id;
        onNew(d.data());
      }, (e) => log('Alert feed ' + coll, e)));
    };
    feed('sms', (m) => {
      if (!prefs.sms) return;
      const dir = m.type === 'out' ? 'sent' : 'received';
      notify('Kavach · ' + w.name + ' ' + dir + ' an SMS', counterpart(m.address) + ': ' + (m.body || ''), slot.key, childId);
    });
    feed('calls', (c) => {
      if (!prefs.missed || !isMissedCall(c.type)) return;
      notify('Kavach · ' + w.name + ' — ' + (c.type === 'rejected' ? 'rejected' : 'missed') + ' call', counterpart(c.number), slot.key, childId);
    });
    return w;
  }

  function onDevicesSnap(slot, entry, snap) {
    const seen = new Set();
    snap.docs.forEach((d) => {
      const data = d.data();
      seen.add(d.id);
      let w = entry.children.get(d.id);
      if (!w) {
        w = watchChild(slot, d.id, data);
        entry.children.set(d.id, w);
      } else {
        w.name = displayName(data, d.id);
        if (prefs.battery && batteryAlert(w.battery, data.battery)) {
          notify('Kavach · ' + w.name + ' battery low', 'Battery is at ' + data.battery.level + '% and not charging.', slot.key, d.id);
        }
        w.battery = data.battery || null;
      }
      const ls = data.lastSeen && typeof data.lastSeen.toMillis === 'function' ? data.lastSeen.toMillis() : null;
      if (ls !== w.lastSeen) { w.lastSeen = ls; w.silentNotified = false; }
    });
    for (const [id, w] of entry.children) {
      if (!seen.has(id)) { w.stops.forEach((f) => f()); entry.children.delete(id); }
    }
  }

  function checkSilent() {
    if (!prefs.silent) return;
    const now = Date.now();
    for (const [key, entry] of watched) {
      for (const [childId, w] of entry.children) {
        if (!w.silentNotified && isSilent(w.lastSeen, now)) {
          w.silentNotified = true;
          notify('Kavach · ' + w.name + ' is silent', 'No report from Kavach Kid for 24 hours. The phone may be off, offline or Kavach Kid stopped.', key, childId);
        }
      }
    }
  }
  setInterval(checkSilent, SILENT_CHECK_MS);

  function unwatch(key) {
    const entry = watched.get(key);
    if (!entry) return;
    try { entry.stopDevices(); } catch (e) { log('alerts unsubscribe', e); }
    entry.children.forEach((w) => w.stops.forEach((f) => { try { f(); } catch (_) { /* gone */ } }));
    watched.delete(key);
  }

  /** Starts alerts for newly signed-in accounts and stops them for signed-out ones. */
  function sync() {
    const live = new Map(slots().map((sl) => [sl.key, sl]));
    for (const [key, entry] of watched) {
      const sl = live.get(key);
      if (!sl || sl.user.uid !== entry.uid) unwatch(key);
    }
    for (const [key, slot] of live) {
      if (watched.has(key)) continue;
      const entry = { uid: slot.user.uid, children: new Map(), stopDevices: null };
      watched.set(key, entry);
      entry.stopDevices = onSnapshot(
        query(collection(slot.db, 'devices'), where('ownerUid', '==', slot.user.uid)),
        (snap) => onDevicesSnap(slot, entry, snap),
        (e) => log('Alert devices', e)
      );
    }
  }

  return {
    sync,
    prefs: () => ({ ...prefs }),
    setPrefs(patch) {
      prefs = { ...prefs, ...patch };
      storeSet('kavach.notify', JSON.stringify(prefs));
    }
  };
}
