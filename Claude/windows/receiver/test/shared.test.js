'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const f = require('../src/shared/format.js');
const { parseFirebaseConfig } = require('../src/shared/config.js');

test('pairing code: fixed length, safe alphabet, no look-alikes', () => {
  let seed = 7;
  const rnd = (n) => { seed = (seed * 1103515245 + 12345) % 2147483648; return seed % n; };
  for (let i = 0; i < 500; i++) {
    const code = f.generatePairingCode(rnd);
    assert.equal(code.length, 6);
    assert.ok(f.isValidPairingCode(code), code);
  }
  for (const c of '0O1IL') assert.ok(!f.PAIRING_ALPHABET.includes(c), c);
  assert.ok(!f.isValidPairingCode('ABCDE0'));
  assert.ok(!f.isValidPairingCode('abcdef'));
  assert.ok(f.isValidPairingCode('ABCDE2'));
});

test('sms and call labels', () => {
  assert.equal(f.smsDirection('in'), 'Received from');
  assert.equal(f.smsDirection('out'), 'Sent to');
  assert.equal(f.smsDirection(''), 'SMS (unknown)');
  assert.equal(f.callLabel('missed'), 'Missed');
  assert.equal(f.callLabel('rejected'), 'Rejected');
  assert.equal(f.callLabel('weird'), 'Call');
  assert.equal(f.counterpart('  '), 'Unknown number');
  assert.equal(f.counterpart('+919800000000'), '+919800000000');
});

test('call duration', () => {
  assert.equal(f.callDuration(0), '—');
  assert.equal(f.callDuration(undefined), '—');
  assert.equal(f.callDuration(42), '42s');
  assert.equal(f.callDuration(65), '1m 05s');
  assert.equal(f.callDuration(3600), '60m 00s');
});

test('time formatting', () => {
  assert.equal(f.formatTime(null), 'Just now');
  // 2026-12-11T08:35:00Z = 14:05 IST
  assert.equal(f.formatTime(Date.UTC(2026, 11, 11, 8, 35), 'Asia/Kolkata'), '11 Dec, 14:05');
  const now = Date.UTC(2026, 11, 11, 12, 0);
  assert.equal(f.ago(null, now), 'never');
  assert.equal(f.ago(now - 30e3, now), 'just now');
  assert.equal(f.ago(now - 5 * 60e3, now), '5 min ago');
  assert.equal(f.ago(now - 3 * 3600e3, now), '3 h ago');
  assert.equal(f.ago(now - 72 * 3600e3, now), '3 d ago');
  assert.equal(f.ago(now + 60e3, now), 'just now');
});

test('battery and locate status', () => {
  assert.equal(f.batteryText(null), 'Battery: unknown');
  assert.equal(f.batteryText({ level: 82, charging: true }), 'Battery: 82% · charging');
  assert.equal(f.batteryText({ level: 15, charging: false }), 'Battery: 15%');
  assert.equal(f.locateStatus('done'), 'Location received.');
  assert.equal(f.locateStatus('pending'), 'Waiting for the phone to answer…');
  assert.equal(f.locateStatus('other'), '');
});

test('firebase config: console JS snippet', () => {
  const r = parseFirebaseConfig(`
    // Your web app's Firebase configuration
    const firebaseConfig = {
      apiKey: "AIzaSyREALKEY",
      authDomain: 'kavach-9de0c.firebaseapp.com',
      projectId: "kavach-9de0c",
      storageBucket: "kavach-9de0c.appspot.com",
      messagingSenderId: "123",
      appId: "1:123:web:abc",
    };`);
  assert.ok(r.ok, r.error);
  assert.equal(r.config.projectId, 'kavach-9de0c');
  assert.equal(r.config.authDomain, 'kavach-9de0c.firebaseapp.com');
});

test('firebase config: JSON, missing keys, junk, placeholder', () => {
  const ok = parseFirebaseConfig('{"apiKey":"k","authDomain":"d","projectId":"p","appId":"a","extra":"x"}');
  assert.ok(ok.ok);
  assert.equal(ok.config.extra, undefined);
  const missing = parseFirebaseConfig('{"apiKey":"k","projectId":"p"}');
  assert.ok(!missing.ok);
  assert.match(missing.error, /authDomain, appId/);
  assert.ok(!parseFirebaseConfig('').ok);
  assert.ok(!parseFirebaseConfig('hello').ok);
  assert.ok(!parseFirebaseConfig('[1,2]').ok);
  assert.ok(!parseFirebaseConfig('{"apiKey":"AIzaSyDUMMY_PLACEHOLDER","authDomain":"d","projectId":"p","appId":"a"}').ok);
});

test('thread key groups the same contact however it is written', () => {
  assert.equal(f.threadKey('+91 98000 00000'), f.threadKey('09800000000'));
  assert.equal(f.threadKey('+919800000000'), 'n:9800000000');
  assert.equal(f.threadKey('VM-HDFCBK'), f.threadKey('AX-HDFCBK-S'));
  assert.equal(f.threadKey('HDFCBK'), 's:hdfcbk');
  assert.equal(f.threadKey(''), 'unknown');
  assert.equal(f.threadKey(null), 'unknown');
  assert.notEqual(f.threadKey('12345'), f.threadKey('54321'));
});

test('groupThreads: newest thread first, messages oldest first, pending counts as newest', () => {
  const msgs = [
    { id: 'a', address: '+919800000000', body: 'hi', type: 'in', ts: 1000 },
    { id: 'b', address: '09800000000', body: 'hello', type: 'out', ts: 3000 },
    { id: 'c', address: 'VM-HDFCBK', body: 'OTP 1', type: 'in', ts: 2000 },
    { id: 'd', address: 'AX-HDFCBK', body: 'OTP 2', type: 'in', ts: null }
  ];
  const t = f.groupThreads(msgs);
  assert.equal(t.length, 2);
  assert.equal(t[0].key, 's:hdfcbk');
  assert.equal(t[0].count, 2);
  assert.deepEqual(t[0].messages.map((m) => m.id), ['c', 'd']);
  assert.equal(t[0].address, 'AX-HDFCBK');
  assert.equal(t[1].key, 'n:9800000000');
  assert.deepEqual(t[1].messages.map((m) => m.id), ['a', 'b']);
  assert.equal(t[1].lastTs, 3000);
  assert.deepEqual(f.groupThreads([]), []);
});

test('threadSnippet', () => {
  assert.equal(f.threadSnippet({ body: 'a\n b', type: 'in' }), 'a b');
  assert.equal(f.threadSnippet({ body: 'ok', type: 'out' }), 'Sent: ok');
  assert.equal(f.threadSnippet({ body: 'x'.repeat(80), type: 'in' }, 10), 'xxxxxxxxx…');
  assert.equal(f.threadSnippet(null), '');
});
