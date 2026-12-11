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
 * pairedAt, else lastSeen). Records without hwId (written before Kavach Kid
 * 1.6.0) are never merged automatically - a name match cannot prove it is the
 * same phone. They get an hwId as soon as that install runs Kavach Kid 1.6.0+.
 *
 * device: { id, hwId, pairedAt, lastSeen }   (times in epoch millis or null)
 * returns [{ from, into }]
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

module.exports = { MERGE_COLLECTIONS, planMerges };
