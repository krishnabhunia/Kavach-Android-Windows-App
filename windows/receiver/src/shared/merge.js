'use strict';

/**
 * Duplicate pairing merge planner (pure, unit-tested).
 *
 * When the same phone is paired again (reinstall, cleared data), Kavach Kid
 * gets a new device record. The parent apps move the old record's history into
 * the newest one, then delete the old record.
 *
 * Only records with the SAME hwId (Android ID - unchanged by a reinstall) are
 * treated as one phone: every older one merges into the newest (latest
 * pairedAt, which only the server sets). Records without hwId (written before Kavach Kid
 * 1.6.0) are never merged automatically - a name match cannot prove it is the
 * same phone. They get an hwId as soon as that install runs Kavach Kid 1.6.0+.
 *
 * device: { id, hwId, pairedAt, lastSeen }   (times in epoch millis or null)
 * returns [{ from, into }]
 */
const MERGE_COLLECTIONS = ['sms', 'calls', 'locations'];

// Only pairedAt counts: the Firestore rules let the server alone set it (at
// pairing) and never change it, whereas lastSeen is written by the phone. A
// record without pairedAt sorts oldest.
function recency(d) {
  return typeof d.pairedAt === 'number' ? d.pairedAt : 0;
}

function newestFirst(a, b) {
  return recency(b) - recency(a) || String(b.id).localeCompare(String(a.id));
}

function planMerges(devices) {
  const byHw = new Map();
  for (const d of devices || []) {
    if (!d || !d.id) continue;
    const hw = typeof d.hwId === 'string' ? d.hwId.trim() : '';
    if (!hw) continue;
    if (!byHw.has(hw)) byHw.set(hw, []);
    byHw.get(hw).push(d);
  }
  const plan = [];
  for (const group of byHw.values()) {
    group.sort(newestFirst);
    for (const old of group.slice(1)) plan.push({ from: old.id, into: group[0].id });
  }
  return plan;
}

function sameValue(a, b) {
  if (a === b) return true;
  if (a && typeof a.isEqual === 'function') return a.isEqual(b);   // Firestore Timestamp, GeoPoint, ...
  if (Array.isArray(a)) return Array.isArray(b) && a.length === b.length && a.every((v, i) => sameValue(v, b[i]));
  if (a && b && typeof a === 'object' && typeof b === 'object') return sameRecord(a, b, false);
  return false;
}

/**
 * True when two telemetry records hold the same data, ignoring mergedFrom at
 * the top level. Used before deleting an old record's document whose id is
 * already present under the new pairing: only an identical copy counts as
 * "already moved"; anything else stops the merge and keeps the old history.
 */
function sameRecord(a, b, ignoreMergedFrom = true) {
  if (!a || !b) return false;
  const keys = (o) => Object.keys(o).filter((k) => !(ignoreMergedFrom && k === 'mergedFrom')).sort();
  const ka = keys(a);
  const kb = keys(b);
  return ka.length === kb.length && ka.every((k, i) => k === kb[i] && sameValue(a[k], b[k]));
}

module.exports = { MERGE_COLLECTIONS, planMerges, sameRecord };
