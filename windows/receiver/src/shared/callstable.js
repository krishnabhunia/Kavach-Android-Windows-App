'use strict';

/**
 * Rules for the Calls table of Kavach Desktop, shared with the tests:
 * the call-type filter, the column widths and what "Copy table" copies.
 * No DOM here; app.js draws from these.
 */

// ---------- call-type filter ----------

const KINDS = ['in', 'out', 'missed'];
const KIND_LABELS = { in: 'Incoming', out: 'Outgoing', missed: 'Missed' };

/**
 * The filter a call belongs to. Every call is in exactly one, so the three
 * counts add up to the total: an incoming call that was answered is "in", a
 * call that was made is "out", and every call that was not answered (missed,
 * rejected, blocked, voicemail) or has an unknown type is "missed". The Type
 * column still shows the exact word.
 */
function callKind(type) {
  if (type === 'in') return 'in';
  if (type === 'out') return 'out';
  return 'missed';
}

function allKinds() {
  return { in: true, out: true, missed: true };
}

function countKinds(calls) {
  const n = { in: 0, out: 0, missed: 0 };
  for (const c of calls || []) n[callKind(c && c.type)] += 1;
  return n;
}

/** The calls whose filter is ticked; input order kept. */
function filterCalls(calls, ticked) {
  const on = ticked || {};
  return (calls || []).filter((c) => on[callKind(c && c.type)] === true);
}

function isAllTicked(ticked) {
  return KINDS.every((k) => ticked && ticked[k] === true);
}

function isNoneTicked(ticked) {
  return KINDS.every((k) => !(ticked && ticked[k] === true));
}

/** The line shown instead of rows, or '' when there are rows. */
function emptyText(total, searched, shown, ticked) {
  if (!total) return 'No calls yet. Calls on the child\'s phone appear here.';
  if (shown) return '';
  if (!searched) return 'No calls match your search.';
  if (isNoneTicked(ticked)) return 'Tick Incoming, Outgoing or Missed to see calls.';
  return 'No calls of the ticked types.';
}

// ---------- column widths ----------

// The last column (Time) has no line to drag: it takes the width that is left.
const COLUMNS = ['srno', 'type', 'name', 'number', 'duration', 'time'];
const RESIZABLE = COLUMNS.slice(0, -1);
const COLUMN_LABELS = { srno: 'SrNo.', type: 'Type', name: 'Contact Name', number: 'Number', duration: 'Duration', time: 'Time' };
const MIN_WIDTH = 60;      // the narrowest a column can be dragged or fitted to
const KEPT_MIN_WIDTH = 40; // a column the browser laid out narrower than 60 px (SrNo.) keeps that width until it is dragged
const MAX_WIDTH = 1200;
const LAST_MIN_WIDTH = 150;

/** The width a drag, a double-click or the arrow keys may set. */
function clampWidth(px) {
  const n = Math.round(Number(px));
  if (!Number.isFinite(n)) return MIN_WIDTH;
  return Math.min(MAX_WIDTH, Math.max(MIN_WIDTH, n));
}

/** A width taken over as it is on screen (the columns that were not dragged) or read back from a save. */
function keepWidth(px) {
  const n = Math.round(Number(px));
  if (!Number.isFinite(n)) return MIN_WIDTH;
  return Math.min(MAX_WIDTH, Math.max(KEPT_MIN_WIDTH, n));
}

/**
 * Saved widths ({ srno: 64, ... } as JSON) or null. Null means "default
 * widths": anything missing, damaged or out of range is treated as never saved,
 * so a bad value can never hide a column.
 */
function parseWidths(json) {
  if (typeof json !== 'string' || !json) return null;
  let raw;
  try { raw = JSON.parse(json); } catch (_) { return null; }
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const out = {};
  for (const key of RESIZABLE) {
    const n = Number(raw[key]);
    if (!Number.isFinite(n) || n < KEPT_MIN_WIDTH || n > MAX_WIDTH) return null;
    out[key] = Math.round(n);
  }
  return out;
}

function serializeWidths(widths) {
  const out = {};
  for (const key of RESIZABLE) out[key] = keepWidth(widths[key]);
  return JSON.stringify(out);
}

/** Narrowest the table may be with these widths: the five set columns + Time. */
function minTableWidth(widths) {
  return RESIZABLE.reduce((sum, key) => sum + keepWidth(widths[key]), LAST_MIN_WIDTH);
}

// ---------- Copy table ----------

// One cell on one line: a tab or a line break inside a value would move the
// rest of the row into the wrong cells.
function cellText(value) {
  return String(value == null ? '' : value).replace(/[\t\r\n]+/g, ' ').trim();
}

function escapeHtml(text) {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

/**
 * What "Copy table" copies: exactly what is on screen. The heading row, then
 * for every day group its title and, when the group is open, its rows.
 *
 * view = { header: [..6], groups: [{ title, open, rows: [[..6], ...] }] }
 * Returns { text, html, rows }:
 *   text - tab-separated lines, for Notepad, chats and mail;
 *   html - the same as a table whose cells are marked as text, which Excel
 *          takes first: a number such as +919000011111 keeps its "+" and a
 *          name that starts with "=" is not run as a formula;
 *   rows - how many call rows were copied (titles and the heading not counted).
 */
function tableCopy(view) {
  const header = (view && view.header || []).map(cellText);
  const groups = view && view.groups || [];
  const lines = [header.join('\t')];
  const td = (text, tag = 'td') =>
    '<' + tag + ' style="mso-number-format:\'\\@\'">' + escapeHtml(text) + '</' + tag + '>';
  const html = ['<table>', '<tr>' + header.map((h) => td(h, 'th')).join('') + '</tr>'];
  let rows = 0;
  for (const g of groups) {
    const title = cellText(g.title);
    lines.push(title);
    html.push('<tr><td colspan="' + Math.max(1, header.length) + '" style="mso-number-format:\'\\@\'"><b>' +
      escapeHtml(title) + '</b></td></tr>');
    if (!g.open) continue;
    for (const row of g.rows || []) {
      const cells = row.map(cellText);
      lines.push(cells.join('\t'));
      html.push('<tr>' + cells.map((c) => td(c)).join('') + '</tr>');
      rows += 1;
    }
  }
  html.push('</table>');
  return { text: lines.join('\r\n'), html: html.join(''), rows };
}

function copyMessage(rows) {
  if (!rows) return 'Nothing to copy · open a day or change the filter';
  return '✓ Copied ' + rows + (rows === 1 ? ' call' : ' calls') + ' · paste into Excel with Ctrl+V';
}

module.exports = {
  KINDS, KIND_LABELS, callKind, allKinds, countKinds, filterCalls, isAllTicked, isNoneTicked, emptyText,
  COLUMNS, RESIZABLE, COLUMN_LABELS, MIN_WIDTH, KEPT_MIN_WIDTH, MAX_WIDTH, LAST_MIN_WIDTH,
  clampWidth, keepWidth, parseWidths, serializeWidths, minTableWidth,
  cellText, tableCopy, copyMessage
};
