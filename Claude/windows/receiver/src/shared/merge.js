'use strict';

/**
 * Duplicate pairing merge planner (pure, unit-tested).
 *
 * When the same phone is paired again (reinstall, cleared data), Kavach Kid
 * gets a new device record. The parent apps find such duplicates and move the
 * old record's history into the newest one, then delete the old record.
 *
 * device: { id, hwId, name, pairedAt, lastSeen }  (times in epoch millis or null)
 * returns [{ from, into, reason }]
 *
 *  1. Same hwId (Android ID, same on reinstall): every older record merges into
 *     the newest (latest pairedAt, else lastSeen).
 *  2. Records from before hwId existed (no hwId): merged only when exactly one
 *     newer record with an hwId has the same name AND was paired after the old
 *     record last reported, i.e. the old install went silent before the new one
 *     was paired. Anything ambiguous is left alone.
 */
const MERGE_COLLECTIONS = ['sms', 'calls', 'locations'];

function recency(d) {
  if (typeof d.pairedAt === 'number') return d.pairedAt;
  if (typeof d.lastSeen === 'number') return d.lastSeen;
  return 0;
}

function newestFirst(a, b) {
  return recency(b) - recency(a) || String(b.id).localeCompare(String(a.id));
}

function planMerges(devices) {
  const list = (devices || []).filter((d) => d && d.id);
  const plan = [];
  const keepOf = new Map(); // hwId -> kept device

  const byHw = new Map();
  for (const d of list) {
    const hw = typeof d.hwId === 'string' ? d.hwId.trim() : '';
    if (!hw) continue;
    if (!byHw.has(hw)) byHw.set(hw, []);
    byHw.get(hw).push(d);
  }
  for (const [hw, group] of byHw) {
    group.sort(newestFirst);
    keepOf.set(hw, group[0]);
    for (const old of group.slice(1)) plan.push({ from: old.id, into: group[0].id, reason: 'same-phone' });
  }

  const kept = [...keepOf.values()];
  for (const d of list) {
    const hw = typeof d.hwId === 'string' ? d.hwId.trim() : '';
    if (hw) continue;
    const name = (d.name || '').trim();
    if (!name) continue;
    const silentSince = typeof d.lastSeen === 'number' ? d.lastSeen : 0;
    const targets = kept.filter((k) =>
      (k.name || '').trim() === name &&
      typeof k.pairedAt === 'number' &&
      k.pairedAt >= silentSince &&
      k.id !== d.id);
    if (targets.length === 1) plan.push({ from: d.id, into: targets[0].id, reason: 'legacy-same-name' });
  }
  return plan;
}

module.exports = { MERGE_COLLECTIONS, planMerges };
