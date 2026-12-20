'use strict';

// Rules of the Calls table (1.21.0): the type filter, the column widths and "Copy table".
const test = require('node:test');
const assert = require('node:assert/strict');
const {
  KINDS, callKind, allKinds, countKinds, filterCalls, isAllTicked, isNoneTicked, emptyText,
  COLUMNS, RESIZABLE, MIN_WIDTH, KEPT_MIN_WIDTH, MAX_WIDTH, LAST_MIN_WIDTH,
  clampWidth, keepWidth, parseWidths, serializeWidths, minTableWidth, cellText, tableCopy, copyMessage
} = require('../src/shared/callstable.js');
const { callLabel } = require('../src/shared/format.js');

const call = (type, number = '+919000011111') => ({ type, number, duration: 5, ts: 1 });
const CALLS = ['in', 'missed', 'out', 'rejected', 'in', 'out', 'blocked', 'voicemail', ''].map((t) => call(t));

test('every call belongs to exactly one filter, so the three counts add up to the total', () => {
  assert.equal(callKind('in'), 'in');
  assert.equal(callKind('out'), 'out');
  // Not answered: missed, rejected, blocked, voicemail. An unknown type is never lost either.
  for (const t of ['missed', 'rejected', 'blocked', 'voicemail', '', undefined, 'new-type']) assert.equal(callKind(t), 'missed', String(t));
  const n = countKinds(CALLS);
  assert.deepEqual(n, { in: 2, out: 2, missed: 5 });
  assert.equal(n.in + n.out + n.missed, CALLS.length);
  assert.deepEqual(countKinds([]), { in: 0, out: 0, missed: 0 });
  assert.deepEqual(countKinds(null), { in: 0, out: 0, missed: 0 });
});

test('the Type column keeps the exact word for a call filed under Missed', () => {
  assert.equal(callKind('rejected'), 'missed');
  assert.equal(callLabel('rejected'), 'Rejected');
  assert.equal(callLabel('voicemail'), 'Voicemail');
});

test('the filter shows any mix of ticked types and keeps the order', () => {
  assert.equal(filterCalls(CALLS, allKinds()).length, CALLS.length);
  assert.deepEqual(filterCalls(CALLS, { in: true, out: false, missed: false }).map((c) => c.type), ['in', 'in']);
  assert.deepEqual(filterCalls(CALLS, { in: true, out: false, missed: true }).map((c) => c.type),
    ['in', 'missed', 'rejected', 'in', 'blocked', 'voicemail', '']);
  assert.deepEqual(filterCalls(CALLS, { in: false, out: false, missed: false }), []);
  // Only a real tick counts: a damaged filter shows nothing rather than everything.
  assert.deepEqual(filterCalls(CALLS, { in: 'yes', out: 1 }), []);
  assert.deepEqual(filterCalls(CALLS, null), []);
  assert.ok(isAllTicked(allKinds()));
  assert.ok(!isAllTicked({ in: true, out: true, missed: false }));
  assert.ok(isNoneTicked({ in: false, out: false, missed: false }));
  assert.ok(!isNoneTicked({ in: false, out: true, missed: false }));
  assert.deepEqual(KINDS, ['in', 'out', 'missed']);
});

test('the line under the bar says why no row is shown', () => {
  const all = allKinds();
  assert.match(emptyText(0, 0, 0, all), /^No calls yet\./);
  assert.equal(emptyText(9, 9, 9, all), '');
  assert.equal(emptyText(9, 0, 0, all), 'No calls match your search.');
  assert.equal(emptyText(9, 4, 0, { in: false, out: false, missed: false }), 'Tick Incoming, Outgoing or Missed to see calls.');
  assert.equal(emptyText(9, 4, 0, { in: false, out: true, missed: false }), 'No calls of the ticked types.');
});

test('a column never gets narrower than 60 px or absurdly wide', () => {
  assert.equal(MIN_WIDTH, 60);
  assert.equal(clampWidth(10), 60);
  assert.equal(clampWidth(-500), 60);
  assert.equal(clampWidth(213.6), 214);
  assert.equal(clampWidth(99999), MAX_WIDTH);
  assert.equal(clampWidth('abc'), 60);
  assert.equal(clampWidth(NaN), 60);
});

test('a column that was not dragged keeps the width it has on screen', () => {
  // SrNo. is about 56 px by default: dragging another column must not move it to 60.
  assert.equal(KEPT_MIN_WIDTH, 40);
  assert.equal(keepWidth(56.2), 56);
  assert.equal(keepWidth(12), 40);
  assert.equal(keepWidth(99999), MAX_WIDTH);
  assert.equal(keepWidth('abc'), 60);
  const w = { srno: 56, type: 132, name: 683, number: 220, duration: 128 };
  assert.deepEqual(parseWidths(serializeWidths(w)), w);
});

test('Time, the last column, has no line to drag', () => {
  assert.deepEqual(COLUMNS, ['srno', 'type', 'name', 'number', 'duration', 'time']);
  assert.deepEqual(RESIZABLE, ['srno', 'type', 'name', 'number', 'duration']);
});

test('saved widths come back as saved; anything damaged means "default widths"', () => {
  const w = { srno: 64, type: 130, name: 268, number: 200, duration: 120 };
  assert.deepEqual(parseWidths(serializeWidths(w)), w);
  assert.equal(serializeWidths({ ...w, time: 400, extra: 1 }), JSON.stringify(w));
  for (const bad of [null, undefined, '', 'not json', '[]', '"x"', '42', 'null',
    JSON.stringify({ srno: 64 }),                       // a column missing
    JSON.stringify({ ...w, name: 5 }),                  // would hide the column
    JSON.stringify({ ...w, name: MAX_WIDTH + 1 }),
    JSON.stringify({ ...w, name: 'wide' }),
    JSON.stringify({ ...w, name: null })]) {
    assert.equal(parseWidths(bad), null, String(bad));
  }
  assert.equal(minTableWidth(w), 64 + 130 + 268 + 200 + 120 + LAST_MIN_WIDTH);
});

const VIEW = {
  header: ['SrNo.', 'Type', 'Contact Name', 'Number', 'Duration', 'Time'],
  groups: [
    { title: 'Today (2)', open: true, rows: [
      ['1', 'Missed', '–', '+91 90000 55555', '—', '20 Dec, 12:58'],
      ['2', 'Rejected', '–', '+91 80000 44444', '—', '20 Dec, 11:31']] },
    { title: 'Yesterday (1)', open: true, rows: [['1', 'Missed', 'Papa', '+91 90000 22222', '—', '19 Dec, 20:14']] },
    { title: 'This week (1)', open: false, rows: [['1', 'Missed', '–', '+91 80000 88888', '—', '17 Dec, 16:02']] }
  ]
};

test('Copy table copies what is on screen: headings, day titles, rows of open days only', () => {
  const copy = tableCopy(VIEW);
  assert.equal(copy.rows, 3);
  assert.deepEqual(copy.text.split('\r\n'), [
    'SrNo.\tType\tContact Name\tNumber\tDuration\tTime',
    'Today (2)',
    '1\tMissed\t–\t+91 90000 55555\t—\t20 Dec, 12:58',
    '2\tRejected\t–\t+91 80000 44444\t—\t20 Dec, 11:31',
    'Yesterday (1)',
    '1\tMissed\tPapa\t+91 90000 22222\t—\t19 Dec, 20:14',
    'This week (1)'
  ]);
  // The closed day's row is on neither clipboard format.
  assert.doesNotMatch(copy.text, /80000 88888/);
  assert.doesNotMatch(copy.html, /80000 88888/);
});

test('the Excel copy has one cell per value, every cell marked as text', () => {
  const copy = tableCopy(VIEW);
  assert.match(copy.html, /^<table><tr><th /);
  assert.match(copy.html, /<\/table>$/);
  assert.equal((copy.html.match(/<tr>/g) || []).length, 1 + 3 + 3); // heading + 3 day titles + 3 calls
  assert.equal((copy.html.match(/<td /g) || []).length, 3 + 3 * 6);
  assert.equal((copy.html.match(/<th /g) || []).length, 6);
  // Text format: Excel keeps "+91..." as typed and does not run "=..." as a formula.
  const cells = copy.html.match(/<t[dh] [^>]*>/g);
  for (const c of cells) assert.match(c, /mso-number-format:'\\@'/);
  assert.match(copy.html, /<td colspan="6" [^>]*><b>Today \(2\)<\/b><\/td>/);
});

test('a value can never break out of its cell or the table', () => {
  const copy = tableCopy({
    header: ['Name', 'Number'],
    groups: [{ title: 'Today <1>', open: true, rows: [['=HYPERLINK("http://x")\tx\r\ny', '<b>&"1"</b>']] }]
  });
  assert.equal(cellText(' a\tb\r\nc '), 'a b c');
  assert.equal(cellText(null), '');
  assert.equal(copy.text.split('\r\n').length, 3);
  assert.equal(copy.text.split('\r\n')[2].split('\t').length, 2);
  assert.match(copy.html, /&lt;b&gt;&amp;&quot;1&quot;&lt;\/b&gt;/);
  assert.match(copy.html, /Today &lt;1&gt;/);
  assert.doesNotMatch(copy.html, /<b>&/);
});

test('nothing on screen copies nothing, and the message says so', () => {
  assert.equal(tableCopy({ header: VIEW.header, groups: [] }).rows, 0);
  assert.equal(tableCopy({ header: VIEW.header, groups: [{ title: 'Today (3)', open: false, rows: [['1']] }] }).rows, 0);
  assert.equal(tableCopy(null).rows, 0);
  assert.match(copyMessage(0), /^Nothing to copy/);
  assert.equal(copyMessage(1), '✓ Copied 1 call · paste into Excel with Ctrl+V');
  assert.equal(copyMessage(3), '✓ Copied 3 calls · paste into Excel with Ctrl+V');
});
