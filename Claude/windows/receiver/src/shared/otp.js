'use strict';

/**
 * Pure OTP detection shared by the renderer and the tests.
 *
 * Keyword-gated so that ordinary numbers in an SMS (phone numbers, amounts,
 * order ids, dates) do not get flagged as a one-time passcode. A message is
 * treated as an OTP only when it both mentions an OTP-like word AND contains a
 * 4–8 digit run; the run nearest a keyword is taken as the code.
 *
 * detectOtp(text) returns null, or { code, match, start, end }:
 *   code  - the passcode as plain digits (separators stripped), e.g. "123456"
 *   match - the exact substring that was found, e.g. "123 456"
 *   start/end - the match's character range within `text`, so the caller can
 *               highlight exactly what was detected without re-searching.
 */

// OTP-ish words. Ordered longer-first only for readability; matching is global.
const OTP_KEYWORDS =
  /\b(?:one[\s-]?time|verification|verify|passcode|pass\s?code|security\s?code|login\s?code|auth(?:entication)?\s?code|otp|code|pin)\b/i;

// A passcode candidate: either two SHORT digit groups (each ≤4 digits) split by
// a single space, NBSP or hyphen ("123 456", "12-3456", "1234 5678"), or a
// single 4–8 digit run. Each half of a split is capped at 4 digits and the
// separator excludes newlines/tabs, so a complete code followed by unrelated
// text ("123456\n10 min", "123456 valid 10") is NOT merged — the standalone
// run wins instead. The split form is listed first so a genuine split is
// preferred over matching just one of its halves.
const CODE_CANDIDATE = /\b\d{1,4}[  -]\d{1,4}\b|\b\d{4,8}\b/g;

function keywordPositions(text) {
  const re = new RegExp(OTP_KEYWORDS.source, 'gi');
  const positions = [];
  let m;
  while ((m = re.exec(text)) !== null) {
    positions.push(m.index);
    if (m.index === re.lastIndex) re.lastIndex++; // guard against zero-width
  }
  return positions;
}

function detectOtp(text) {
  if (typeof text !== 'string' || text.length === 0) return null;
  if (!OTP_KEYWORDS.test(text)) return null;

  const keywords = keywordPositions(text);
  if (keywords.length === 0) return null;

  const re = new RegExp(CODE_CANDIDATE.source, 'g');
  let best = null;
  let bestDist = Infinity;
  let m;
  while ((m = re.exec(text)) !== null) {
    const raw = m[0];
    const digits = raw.replace(/\D/g, '');
    if (digits.length < 4 || digits.length > 8) continue;
    const start = m.index;
    for (const k of keywords) {
      const dist = Math.abs(start - k);
      if (dist < bestDist) {
        bestDist = dist;
        best = { code: digits, match: raw, start, end: start + raw.length };
      }
    }
    if (m.index === re.lastIndex) re.lastIndex++;
  }
  return best;
}

module.exports = { detectOtp };
