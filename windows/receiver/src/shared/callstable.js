'use strict';

const { callLabel, counterpart } = require('./format.js');

// ---------- call-type filter ----------

const FILTER_TYPES = ['in', 'out', 'missed'];

// Other types retain their own display labels in All calls.
function callKind(type) {
  return FILTER_TYPES.includes(type) ? type : 'other';
}

function filterCalls(calls, kind = 'all', query = '', nameFor = () => '') {
  if (kind !== 'all' && !FILTER_TYPES.includes(kind)) return [];
  const needle = query.trim().toLowerCase();
  // A partial number may cross formatting boundaries. Keep all digits, including country codes.
  const digits = /^[+\d().\s-]+$/.test(needle) ? needle.replace(/\D/g, '') : '';
  return (calls || []).filter((call) => {
    if (kind !== 'all' && kind !== call.type) return false;
    if (!needle) return true;
    const number = String(call.number || '');
    return counterpart(number).toLowerCase().includes(needle) ||
      (digits && number.replace(/\D/g, '').includes(digits)) ||
      String(nameFor(number) || '').toLowerCase().includes(needle) ||
      String(callLabel(call.type)).toLowerCase().includes(needle);
  });
}

// ---------- column widths ----------

const COLUMNS = ['srno', 'type', 'name', 'number', 'duration', 'time'];
const COLUMN_LABELS = { srno: 'SrNo.', type: 'Type', name: 'Contact Name', number: 'Number', duration: 'Duration', time: 'Time' };
const MIN_WIDTH = 60;      // the narrowest a column can be dragged or fitted to
const KEPT_MIN_WIDTH = 40; // keep narrower existing widths (e.g. SrNo.) until dragged
const MAX_WIDTH = 1200;
const LEGACY_TIME_WIDTH = 150; // 1.21.0 reserved this much space for Time without saving it

/** The width a drag, a double-click or the arrow keys may set. */
function clampWidth(px, current = MIN_WIDTH) {
  const n = Math.round(Number(px));
  if (!Number.isFinite(n)) return MIN_WIDTH;
  // A legacy narrow column must not grow when the user drags it to the left.
  const minimum = Math.min(MIN_WIDTH, keepWidth(current));
  return Math.min(MAX_WIDTH, Math.max(minimum, n));
}

/** A width taken over as it is on screen (the columns that were not dragged) or read back from a save. */
function keepWidth(px) {
  const n = Math.round(Number(px));
  if (!Number.isFinite(n)) return MIN_WIDTH;
  return Math.min(MAX_WIDTH, Math.max(KEPT_MIN_WIDTH, n));
}

/** Preserve all five saved widths from 1.21.0. Malformed saves use the default layout. */
function parseWidths(json) {
  if (typeof json !== 'string' || !json) return null;
  let raw;
  try { raw = JSON.parse(json); } catch (_) { return null; }
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const out = {};
  for (const key of COLUMNS) {
    const n = key === 'time' && raw.time === undefined ? LEGACY_TIME_WIDTH : raw[key];
    if (!Number.isFinite(n) || n < KEPT_MIN_WIDTH || n > MAX_WIDTH) return null;
    out[key] = Math.round(n);
  }
  return out;
}

function serializeWidths(widths) {
  const out = {};
  for (const key of COLUMNS) out[key] = keepWidth(widths[key]);
  return JSON.stringify(out);
}

function minTableWidth(widths) {
  return COLUMNS.reduce((sum, key) => sum + keepWidth(widths[key]), 0);
}

// ---------- Copy table ----------

// A tab or a line break inside a value would move the rest of the row into the wrong cells.
function cellText(value) {
  return String(value == null ? '' : value).replace(/[\t\r\n]+/g, ' ').trim();
}

function escapeHtml(text) {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

/**
 * The renderer supplies full cell values for the expanded call rows in display order.
 * Use the same six columns in tab-separated text and HTML, with text formatting for Excel.
 */
function tableCopy(view) {
  if (!view || !view.length) return { text: '', html: '', rows: 0 };
  const header = COLUMNS.map((key) => COLUMN_LABELS[key]);
  const lines = [header.join('\t')];
  const td = (text, tag = 'td') =>
    '<' + tag + ' style="mso-number-format:\'\\@\'">' + escapeHtml(text) + '</' + tag + '>';
  const html = ['<table>', '<tr>' + header.map((h) => td(h, 'th')).join('') + '</tr>'];
  for (const row of view) {
    const cells = COLUMNS.map((_, i) => cellText(row[i]));
    lines.push(cells.join('\t'));
    html.push('<tr>' + cells.map((c) => td(c)).join('') + '</tr>');
  }
  html.push('</table>');
  return { text: lines.join('\r\n'), html: html.join(''), rows: view.length };
}

function copyMessage(rows) {
  if (!rows) return 'Nothing to copy · open a day or change the filter';
  return '✓ Copied ' + rows + (rows === 1 ? ' call' : ' calls') + ' with headers';
}

module.exports = {
  callKind, filterCalls,
  COLUMNS, COLUMN_LABELS, MIN_WIDTH, MAX_WIDTH,
  clampWidth, keepWidth, parseWidths, serializeWidths, minTableWidth,
  cellText, tableCopy, copyMessage
};
