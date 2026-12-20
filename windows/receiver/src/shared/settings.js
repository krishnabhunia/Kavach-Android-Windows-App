'use strict';

/**
 * Pure helpers for Settings, accounts, alerts and About Us (unit-tested).
 * The same rules are mirrored in the Android apps.
 */

const DEVELOPER_EMAIL = 'kri.subsc@gmail.com';
const LINKEDIN_URL = 'https://www.linkedin.com/in/krishnabhunia/';
const FACEBOOK_URL = 'https://www.facebook.com/kdbhunia/';
const REPORT_TYPES = ['Suggestion', 'Feedback', 'Bug', 'Error'];
const BATTERY_LOW = 15;
const SILENT_AFTER_MS = 24 * 60 * 60 * 1000;

/** The name the parent sees: their own rename (alias) first, then the phone model. */
function displayName(data, id) {
  const alias = data && typeof data.alias === 'string' ? data.alias.trim() : '';
  if (alias) return alias;
  const name = data && typeof data.name === 'string' ? data.name.trim() : '';
  return name || String(id || '').slice(0, 8);
}

/** A rename is 1-40 characters after trimming; returns the cleaned name or null. */
function cleanAlias(text) {
  const t = String(text || '').replace(/\s+/g, ' ').trim();
  return t.length >= 1 && t.length <= 40 ? t : null;
}

/** Remove is confirmed by typing the phone's name as shown (any letter case, extra spaces ignored). */
function isRemoveConfirmed(text, name) {
  const norm = (v) => String(v || '').replace(/\s+/g, ' ').trim().toLowerCase();
  return norm(name) !== '' && norm(text) === norm(name);
}

/** Notify when the battery drops below 15% while not charging (once per drop). */
function batteryAlert(prev, cur) {
  if (!cur || typeof cur.level !== 'number' || cur.charging) return false;
  if (cur.level >= BATTERY_LOW) return false;
  const wasLow = prev && typeof prev.level === 'number' && prev.level < BATTERY_LOW && !prev.charging;
  return !wasLow;
}

/** The child phone has not reported for 24 hours. */
function isSilent(lastSeenMs, now) {
  return typeof lastSeenMs === 'number' && now - lastSeenMs >= SILENT_AFTER_MS;
}

function isMissedCall(type) {
  return type === 'missed' || type === 'rejected';
}

/** Accounts list helpers: one entry per Firebase user, newest wins. */
function upsertAccount(list, acc) {
  const rest = (list || []).filter((a) => a.key !== acc.key && a.uid !== acc.uid);
  return [...rest, { key: acc.key, email: acc.email || '', uid: acc.uid }];
}

function removeAccount(list, key) {
  return (list || []).filter((a) => a.key !== key);
}

function parseAccounts(text) {
  try {
    const v = JSON.parse(text || '[]');
    if (!Array.isArray(v)) return [];
    return v.filter((a) => a && typeof a.key === 'string' && typeof a.uid === 'string')
      .map((a) => ({ key: a.key, email: typeof a.email === 'string' ? a.email : '', uid: a.uid }));
  } catch (_) {
    return [];
  }
}

/** "11-Dec-2026" (the About Us release date format). */
function formatReleaseDate(ms) {
  const d = new Date(ms);
  if (isNaN(d.getTime())) return '';
  const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  return String(d.getDate()).padStart(2, '0') + '-' + months[d.getMonth()] + '-' + d.getFullYear();
}

/**
 * About Us "Send": a mailto link with the standard subject and a context block
 * (app, version, type, time, OS) — never personal data.
 */
function mailtoUrl({ appName, version, type, when, os }) {
  const kind = REPORT_TYPES.includes(type) ? type : 'Feedback';
  const subject = '[' + appName + ' ' + version + '] ' + kind;
  const body = [
    '', '', '',
    '----- please keep this line and the details below -----',
    'App: ' + appName,
    'Version: ' + version,
    'Report type: ' + kind,
    'Date-time: ' + when,
    'System: ' + os,
    'If it helps, attach a screenshot.'
  ].join('\n');
  return 'mailto:' + DEVELOPER_EMAIL + '?subject=' + encodeURIComponent(subject) + '&body=' + encodeURIComponent(body);
}

/** Only these external links may be opened from the app. */
function isAllowedExternal(url) {
  if (url === LINKEDIN_URL || url === FACEBOOK_URL) return true;
  return typeof url === 'string' && url.startsWith('mailto:' + DEVELOPER_EMAIL + '?');
}

/**
 * "15-Dec-2026" from build-info.json ({ "builtAt": "<ISO time>" }, written when
 * the app is built), else ''. The installed files' modified time is NOT used:
 * that is the day the app was installed, not the day it was released.
 */
function releaseDateFromBuildInfo(info) {
  const ms = info && typeof info.builtAt === 'string' ? Date.parse(info.builtAt) : NaN;
  return Number.isFinite(ms) ? formatReleaseDate(ms) : '';
}

module.exports = {
  DEVELOPER_EMAIL, LINKEDIN_URL, FACEBOOK_URL, REPORT_TYPES, BATTERY_LOW, SILENT_AFTER_MS,
  displayName, cleanAlias, isRemoveConfirmed, batteryAlert, isSilent, isMissedCall,
  upsertAccount, removeAccount, parseAccounts, formatReleaseDate, releaseDateFromBuildInfo, mailtoUrl, isAllowedExternal
};
