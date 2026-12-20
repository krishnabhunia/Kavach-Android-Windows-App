'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { normalizeNumber } = require('../src/shared/phone.js');

test('strips spaces and punctuation to digits', () => {
  assert.equal(normalizeNumber('+91 86520 07894'), '8652007894');
  assert.equal(normalizeNumber('86520-07894'), '8652007894');
});

test('country code and plain 10-digit match the same key', () => {
  assert.equal(normalizeNumber('+918652007894'), normalizeNumber('8652007894'));
});

test('leading-0 trunk prefix matches the national number', () => {
  assert.equal(normalizeNumber('08652007894'), '8652007894');
});

test('short codes keep all their digits', () => {
  assert.equal(normalizeNumber('56767'), '56767');
});

test('alphanumeric sender IDs return empty', () => {
  assert.equal(normalizeNumber('JK-DLHVRY-S'), '');
  assert.equal(normalizeNumber('AD-ICICIT'), '');
});

test('null / undefined / empty return empty', () => {
  assert.equal(normalizeNumber(null), '');
  assert.equal(normalizeNumber(undefined), '');
  assert.equal(normalizeNumber(''), '');
});
