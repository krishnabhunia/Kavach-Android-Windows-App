'use strict';

/**
 * Day-bucketing for the Calls and SMS views, shared with the tests.
 *
 * Buckets, in display order: Today, Yesterday, This week, Previous week,
 * This month, Older. "This week" is the current Mon–Sun week minus Today and
 * Yesterday; "Previous week" is the week before that; "This month" is anything
 * earlier but in the current calendar month; everything else is "Older".
 * No time zone maths beyond the host clock (IST has no DST).
 */

const BUCKETS = ['Today', 'Yesterday', 'This week', 'Previous week', 'This month', 'Older'];
const DAY_MS = 86400000;

function startOfDay(ms) {
  const d = new Date(ms);
  d.setHours(0, 0, 0, 0);
  return d.getTime();
}

function dayBucket(ms, now = Date.now()) {
  if (ms === null || ms === undefined) return 'Today';
  const day = startOfDay(ms);
  const today = startOfDay(now);
  const diffDays = Math.round((today - day) / DAY_MS);
  if (diffDays <= 0) return 'Today';
  if (diffDays === 1) return 'Yesterday';

  // Monday-based week containing `today`.
  const dow = (new Date(today).getDay() + 6) % 7; // 0 = Monday
  const weekStart = today - dow * DAY_MS;
  if (day >= weekStart) return 'This week';
  if (day >= weekStart - 7 * DAY_MS) return 'Previous week';

  const n = new Date(now);
  const d = new Date(ms);
  if (d.getFullYear() === n.getFullYear() && d.getMonth() === n.getMonth()) return 'This month';
  return 'Older';
}

/**
 * Group items into ordered buckets. getTs(item) -> ms. Returns
 * [{ bucket, items }] in BUCKET order, only for buckets that have items;
 * items keep their input order.
 */
function groupByDay(items, getTs, now = Date.now()) {
  const map = new Map();
  for (const it of items) {
    const b = dayBucket(getTs(it), now);
    if (!map.has(b)) map.set(b, []);
    map.get(b).push(it);
  }
  return BUCKETS.filter((b) => map.has(b)).map((b) => ({ bucket: b, items: map.get(b) }));
}

module.exports = { BUCKETS, dayBucket, groupByDay };
