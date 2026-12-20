'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { detectCodes } = require('../src/shared/otp.js');

const codes = (t) => detectCodes(t).map((c) => c.code);

test('tags every code in a multi-code message (digits and alphanumeric)', () => {
  const t = 'For the registration number 965365 your OTP against it is 563254 for application number TYUD6365.';
  assert.deepEqual(codes(t), ['965365', '563254', 'TYUD6365']);
  // ranges line up with the original text
  for (const c of detectCodes(t)) assert.equal(t.slice(c.start, c.end), c.code);
});

test('tags a plain OTP with no keyword', () => {
  assert.deepEqual(codes('Test 839748 okay'), ['839748']);
});

test('tags a 4-digit code', () => {
  assert.deepEqual(codes('Test 6748'), ['6748']);
});

test('tags an alphanumeric card-style token', () => {
  assert.deepEqual(codes('ICICI Card XX7005 debited'), ['XX7005']);
});

test('tags a code that ends a sentence (trailing period kept out)', () => {
  assert.deepEqual(codes('Your code is 563254.'), ['563254']);
});

test('skips amounts, dates and times', () => {
  assert.deepEqual(codes('A/c debited INR 50.00 Dt 13-12-26 11:30'), []);
});

test('skips a thousands-separated amount', () => {
  assert.deepEqual(codes('Card debited for INR 1,234.00 today'), []);
});

test('skips long phone / tracking numbers', () => {
  assert.deepEqual(codes('Call 9876543210 now'), []);          // 10 digits
  assert.deepEqual(codes('AWB:153799466035658 shipped'), []);  // 15 digits
});

test('skips plain words with no digit', () => {
  assert.deepEqual(codes('Check Lol Not okay'), []);
});

test('skips tokens shorter than 4', () => {
  assert.deepEqual(codes('PIN 12 and ref 7'), []);
});

test('tags several mixed codes in one message', () => {
  assert.deepEqual(codes('OTP 123456 ref AB12CD done'), ['123456', 'AB12CD']);
});

test('handles empty / non-string input', () => {
  assert.deepEqual(detectCodes(''), []);
  assert.deepEqual(detectCodes(null), []);
  assert.deepEqual(detectCodes(undefined), []);
});

test('accepts an 8-digit code but not a 9-digit run', () => {
  assert.deepEqual(codes('code 12345678 here'), ['12345678']);
  assert.deepEqual(codes('code 123456789 here'), []);
});
