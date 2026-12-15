'use strict';

/**
 * Normalise a phone number to a match key, shared by the contact-name lookup
 * and the tests. The Kavach Kid uploader uses the SAME rule (mirrored in
 * Kotlin) so a call/SMS number and a stored contact resolve to one key.
 *
 * Rule: keep digits only; if 11+ digits, keep the last 10 (drops a country
 * code / trunk prefix, e.g. +91 / leading 0 on Indian numbers); otherwise keep
 * all digits. A value with no digits (alphanumeric sender IDs like
 * "JK-DLHVRY-S") returns "" and never matches a contact.
 */
function normalizeNumber(raw) {
  const digits = String(raw == null ? '' : raw).replace(/\D/g, '');
  if (!digits) return '';
  return digits.length >= 11 ? digits.slice(-10) : digits;
}

module.exports = { normalizeNumber };
