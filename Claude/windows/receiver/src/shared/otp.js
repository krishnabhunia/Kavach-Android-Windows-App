'use strict';

/**
 * Code detection shared by the renderer and the tests.
 *
 * A "code" is any standalone alphanumeric token that looks like a one-time
 * passcode, reference, application or registration number — so a single SMS
 * can contain several, and each is tagged with its own copy button. A token
 * qualifies when ALL hold:
 *   - letters and digits only (no punctuation inside),
 *   - contains at least one digit (plain words are skipped),
 *   - pure-digit codes are 4-8 digits (longer runs are phone / tracking
 *     numbers and are skipped); codes that also contain letters are 4-10 chars,
 *   - it is NOT joined to another digit group by `. , : -` — i.e. it is not
 *     part of an amount, date or time (so "50.00", "13-12-26", "11:30" are
 *     skipped), while a code followed by ordinary sentence punctuation
 *     ("...number TYUD6365.") is still tagged.
 *
 * detectCodes(text) returns an array of { code, start, end } in order, one per
 * code found. detectOtp is kept as a thin wrapper returning the first code (or
 * null) for callers/tests that want a single result.
 */

const TOKEN = /[A-Za-z0-9]+/g;
const JOINERS = '.,:-';

function detectCodes(text) {
  if (typeof text !== 'string' || text.length === 0) return [];
  const out = [];
  let m;
  const re = new RegExp(TOKEN.source, 'g');
  while ((m = re.exec(text)) !== null) {
    const tok = m[0];
    const start = m.index;
    const end = start + tok.length;

    if (!/[0-9]/.test(tok)) continue;            // must contain a digit
    if (tok.length < 4) continue;                // too short to be a code
    const pureDigits = /^[0-9]+$/.test(tok);
    if (pureDigits && tok.length > 8) continue;  // phone / tracking numbers
    if (!pureDigits && tok.length > 10) continue;

    // Skip a token that is part of an amount / date / time: directly joined to
    // another digit group by one of . , : - on either side.
    const before = start > 0 ? text[start - 1] : '';
    const before2 = start > 1 ? text[start - 2] : '';
    const after = end < text.length ? text[end] : '';
    const after2 = end + 1 < text.length ? text[end + 1] : '';
    const joinedBefore = JOINERS.includes(before) && /[0-9]/.test(before2);
    const joinedAfter = JOINERS.includes(after) && /[0-9]/.test(after2);
    if (joinedBefore || joinedAfter) continue;

    out.push({ code: tok, start, end });
  }
  return out;
}

// Backwards-compatible single-result helper.
function detectOtp(text) {
  const codes = detectCodes(text);
  if (!codes.length) return null;
  const first = codes[0];
  return { code: first.code, match: first.code, start: first.start, end: first.end };
}

module.exports = { detectCodes, detectOtp };
