'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { detectOtp } = require('../src/shared/otp.js');

test('detects a plain 6-digit OTP with a keyword', () => {
  const r = detectOtp('Your Flipkart 482913 is the OTP. Do not share.');
  assert.equal(r.code, '482913');
  assert.equal(r.match, '482913');
  assert.equal('Your Flipkart 482913 is the OTP. Do not share.'.slice(r.start, r.end), '482913');
});

test('detects a 4-digit code', () => {
  assert.equal(detectOtp('OTP is 1234').code, '1234');
});

test('normalises a space-split code to digits', () => {
  const r = detectOtp('123 456 is your verification code');
  assert.equal(r.code, '123456');
  assert.equal(r.match, '123 456');
});

test('normalises a hyphen-split code', () => {
  assert.equal(detectOtp('Your login code: 12-3456').code, '123456');
});

test('picks the digit run nearest the keyword when two numbers appear', () => {
  // amount first, OTP second — OTP keyword sits beside 779211
  const r = detectOtp('Paid Rs 2500. Use OTP 779211 to confirm.');
  assert.equal(r.code, '779211');
});

test('ignores long phone-like numbers (>8 digits)', () => {
  // 10-digit number must not be taken even though a keyword is present
  const r = detectOtp('Verification sent to 9876543210, enter code 5521');
  assert.equal(r.code, '5521');
});

test('returns null with no OTP keyword', () => {
  assert.equal(detectOtp('Call me on 482913 later'), null);
});

test('returns null when keyword present but no 4–8 digit run', () => {
  assert.equal(detectOtp('Enter the OTP from the email, code 12'), null);
});

test('handles empty / non-string input', () => {
  assert.equal(detectOtp(''), null);
  assert.equal(detectOtp(null), null);
  assert.equal(detectOtp(undefined), null);
});

test('is case-insensitive on the keyword', () => {
  assert.equal(detectOtp('your one-time Passcode is 908172').code, '908172');
});

// Regression (Codex P2): a complete code followed by an unrelated number must
// not be merged into one over-long code.
test('does not merge a complete OTP with a trailing number across a newline', () => {
  assert.equal(detectOtp('Your OTP is 123456\n10 minutes validity.').code, '123456');
});

test('does not merge a complete OTP with a trailing number across a space', () => {
  assert.equal(detectOtp('Your OTP is 123456 10 minutes validity.').code, '123456');
});

test('does not discard the OTP when a longer combined run would exceed 8 digits', () => {
  // 123456 (OTP) then 7890 — must still return the keyword-adjacent 123456
  assert.equal(detectOtp('Use OTP 123456 7890 is the ref').code, '123456');
});

test('still merges a genuine 8-digit split code (4+4)', () => {
  assert.equal(detectOtp('Your verification code is 1234 5678').code, '12345678');
});
