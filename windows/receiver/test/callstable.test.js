'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  callKind, filterCalls, COLUMNS, MIN_WIDTH, MAX_WIDTH,
  clampWidth, keepWidth, parseWidths, serializeWidths, minTableWidth, cellText, tableCopy, copyMessage
} = require('../src/shared/callstable.js');

const call = (type, number = '+91 90000 11111') => ({ type, number, duration: 5, ts: 1 });
const CALLS = [
  call('in'), call('missed'), call('out'), call('rejected'), call('in', '+91 90000 22222'),
  call('blocked'), call('voicemail'), call(''), call('new-type')
];

test('All calls preserves order and unknown types, each quick filter uses the exact type', () => {
  assert.deepEqual(filterCalls(CALLS), CALLS);
  assert.deepEqual(filterCalls(CALLS, 'all'), CALLS);
  assert.deepEqual(filterCalls(CALLS, 'in'), [CALLS[0], CALLS[4]]);
  assert.deepEqual(filterCalls(CALLS, 'out'), [CALLS[2]]);
  assert.deepEqual(filterCalls(CALLS, 'missed'), [CALLS[1]]);
  assert.deepEqual(filterCalls(CALLS, 'other'), []);
  assert.deepEqual(filterCalls(CALLS, 'rejected'), []);
  assert.deepEqual(filterCalls([]), []);
  assert.deepEqual(filterCalls(null), []);
});

test('only missed calls receive the missed-call styling', () => {
  for (const type of ['in', 'out', 'missed']) assert.equal(callKind(type), type);
  for (const type of ['rejected', 'blocked', 'voicemail', '', undefined, 'new-type']) {
    assert.equal(callKind(type), 'other');
  }
});

test('name and type searches are case-insensitive and intersect the active filter', () => {
  const nameFor = (n) => n.endsWith('22222') ? 'Asha Rao' : null;
  assert.deepEqual(filterCalls(CALLS, 'in', '  sHa RaO  ', nameFor), [CALLS[4]]);
  assert.deepEqual(filterCalls(CALLS, 'out', 'Rao', nameFor), []);
  assert.deepEqual(filterCalls(CALLS, 'all', 'OUTGOING'), [CALLS[2]]);
  assert.deepEqual(filterCalls(CALLS, 'all', 'voice'), [CALLS[6]]);
  assert.deepEqual(filterCalls(CALLS, 'missed', 'rejected'), []);
  assert.deepEqual(filterCalls(CALLS, 'missed', '   '), [CALLS[1]]);
});

test('number search includes the displayed fallback when the phone withheld its number', () => {
  const unknown = call('missed', '');
  const records = [unknown, call('in')];
  assert.deepEqual(filterCalls(records, 'all', 'Unknown number'), [unknown]);
  assert.deepEqual(filterCalls(records, 'missed', 'unknown'), [unknown]);
  assert.deepEqual(filterCalls(records, 'in', 'Unknown number'), []);
});

test('numeric search works across separators, including partial numbers and country codes', () => {
  for (const query of ['90000 22222', '000022', '+91(90000)-22222', '90000.22222']) {
    assert.deepEqual(filterCalls(CALLS, 'in', query), [CALLS[4]], query);
  }
  assert.deepEqual(filterCalls(CALLS, 'in', '+44 90000 22222'), []);
  assert.deepEqual(filterCalls(CALLS, 'all', 'Rao 22222'), []);
  assert.deepEqual(filterCalls(CALLS, 'all', '()'), []);
});

test('new column sizes are bounded by 60 and 1200 pixels', () => {
  assert.equal(MIN_WIDTH, 60);
  assert.equal(clampWidth(10), 60);
  assert.equal(clampWidth(-500), 60);
  assert.equal(clampWidth(213.6), 214);
  assert.equal(clampWidth(99999), MAX_WIDTH);
  assert.equal(clampWidth('abc'), 60);
  assert.equal(clampWidth(NaN), 60);
});

test('other columns retain existing narrow widths when a column is resized', () => {
  assert.equal(keepWidth(56.2), 56);
  assert.equal(keepWidth(12), 40);
  assert.equal(keepWidth(99999), MAX_WIDTH);
  assert.equal(keepWidth('abc'), 60);
});

const OLD_WIDTHS = { srno: 56, type: 130, name: 268, number: 200, duration: 120 };

test('upgrading from five saved widths preserves them and supplies a size for Time', () => {
  const migrated = parseWidths(JSON.stringify(OLD_WIDTHS));
  assert.deepEqual(migrated, { ...OLD_WIDTHS, time: 150 });
  assert.deepEqual(parseWidths(serializeWidths(migrated)), migrated);
});

test('resizing a legacy narrow column to the left cannot make it wider', () => {
  const { srno } = parseWidths(JSON.stringify(OLD_WIDTHS));
  assert.equal(clampWidth(srno - 8, srno), srno);
  assert.equal(clampWidth(srno + 1, srno), srno + 1);
  assert.equal(clampWidth(50, 130), MIN_WIDTH);
});

test('all six column widths round trip and Time contributes to the total', () => {
  assert.deepEqual(COLUMNS, ['srno', 'type', 'name', 'number', 'duration', 'time']);
  const w = { ...OLD_WIDTHS, time: 400 };
  assert.deepEqual(parseWidths(serializeWidths(w)), w);
  assert.equal(serializeWidths({ ...w, extra: 1 }), JSON.stringify(w));
  assert.equal(minTableWidth(w), 56 + 130 + 268 + 200 + 120 + 400);
  assert.equal(minTableWidth({ ...w, time: 60 }), minTableWidth(w) - 340);
});

test('damaged saves fall back to the default layout, including invalid Time widths', () => {
  for (const bad of [null, undefined, '', 'not json', '[]', '"x"', '42', 'null', '{"srno":64}']) {
    assert.equal(parseWidths(bad), null, String(bad));
  }
  for (const key of COLUMNS) {
    for (const value of [5, MAX_WIDTH + 1, 'wide', null, [100]]) {
      assert.equal(parseWidths(JSON.stringify({ ...OLD_WIDTHS, [key]: value })), null, key);
    }
  }
});

const VIEW = [
  ['1', 'Missed', '–', '+91 90000 55555', '—', '20 Dec, 12:58'],
  ['2', 'Rejected', '–', '+91 80000 44444', '—', '20 Dec, 11:31'],
  ['1', 'Missed', 'Papa', '+91 90000 22222', '—', '19 Dec, 20:14']
];

test('Copy table has one heading, then all visible records without day labels or renumbering', () => {
  const copy = tableCopy(VIEW);
  assert.equal(copy.rows, 3);
  assert.deepEqual(copy.text.split('\r\n'), [
    'SrNo.\tType\tContact Name\tNumber\tDuration\tTime',
    '1\tMissed\t–\t+91 90000 55555\t—\t20 Dec, 12:58',
    '2\tRejected\t–\t+91 80000 44444\t—\t20 Dec, 11:31',
    '1\tMissed\tPapa\t+91 90000 22222\t—\t19 Dec, 20:14'
  ]);
});

test('the Excel copy has one cell per value, every cell marked as text', () => {
  const copy = tableCopy(VIEW);
  assert.match(copy.html, /^<table><tr><th /);
  assert.match(copy.html, /<\/table>$/);
  assert.equal((copy.html.match(/<tr>/g) || []).length, 1 + VIEW.length);
  assert.equal((copy.html.match(/<td /g) || []).length, VIEW.length * 6);
  assert.equal((copy.html.match(/<th /g) || []).length, 6);
  assert.doesNotMatch(copy.html, /colspan/);
  assert.match(copy.html, />\+91 90000 55555<\/td>/);
  for (const c of copy.html.match(/<t[dh] [^>]*>/g)) assert.match(c, /mso-number-format:'\\@'/);
});

test('copy keeps full text, escapes markup and isolates tabs and newlines inside each field', () => {
  const name = 'A long contact name that would be clipped in a narrow column';
  const copy = tableCopy([['1', 'Incoming', name + '\tx\r\ny', '<b>&"1"</b>', '5s', '20 Dec, 12:58']]);
  assert.equal(cellText(' a\tb\r\nc '), 'a b c');
  assert.equal(cellText(null), '');
  assert.equal(copy.text.split('\r\n').length, 2);
  assert.equal(copy.text.split('\r\n')[1].split('\t').length, 6);
  assert.ok(copy.text.includes(name + ' x y'));
  assert.ok(copy.html.includes(name + ' x y'));
  assert.match(copy.html, /&lt;b&gt;&amp;&quot;1&quot;&lt;\/b&gt;/);
  assert.doesNotMatch(copy.html, /<b>&/);
});

test('an empty view has no clipboard payload and feedback counts calls only', () => {
  assert.deepEqual(tableCopy([]), { text: '', html: '', rows: 0 });
  assert.equal(tableCopy(null).rows, 0);
  assert.match(copyMessage(0), /^Nothing to copy/);
  assert.equal(copyMessage(1), '✓ Copied 1 call with headers');
  assert.equal(copyMessage(3), '✓ Copied 3 calls with headers');
});
