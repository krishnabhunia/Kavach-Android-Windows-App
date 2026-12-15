# Kavach Desktop — Windows Receiver (parent's PC)

Parent app for Windows. Part of the **first release** together with Kavach Kid
(Android sender).

**Stack:** Electron · Firebase Web SDK (Auth, Firestore) · Leaflet + OpenStreetMap

**App id:** `com.krishna.kavach.desktop` · **Version:** same as `Claude/VERSION` (all Kavach apps share one version) · **Delivery (64-bit):** installer `windows-x64/KavachDesktop_<version>.exe` (per-user, no admin needed; Start menu + desktop shortcut; choose the folder) **or** portable `portable/KavachDesktop_<version>.exe` (runs without installing). Both keep the same settings and sign-in.

## What 1.0.0 does

| SrNo. | Feature | Source in Firestore |
|-------|---------|---------------------|
| 1 | Email + password sign-in (same parent account as the phone apps). The Firebase project is **baked into the build** (`firebase-config.json`); there is no first-run config screen and no way to change the project. | Firebase Auth |
| 2 | Pairing code (6 characters, no look-alikes), retired once a child pairs | `pairingCodes/{code}` |
| 3 | Child picker, battery level / charging, last seen | `devices/{childId}` |
| 4 | Live SMS: **Conversations** (contacts on the left, chat bubbles on the right; received left, sent right) or **All messages** feed | `devices/{childId}/sms` |
| 4a | Duplicate pairing merge: the same phone paired again → old entry's history moves into the new one, old entry deleted (automatic) | `devices/{childId}` |
| 4b | Updates: checks the update feed in this repo's own GitHub Releases (release `claude-feed`, since 1.19.1) at start and every 6 h; top-right **Update to vx.y.z** button only when newer (installer → runs new installer; portable → new exe beside the old one, restarts into it) | `latest.json` |
| 5 | Live call log (type, number, duration, time) | `devices/{childId}/calls` |
| 6 | Locate now + map (latest fix with accuracy circle, last 20 fixes); shows why a phone could not answer | `devices/{childId}/commands`, `locations` |
| 7 | ⚙ **Settings** panel (1.11.0): Accounts (several email accounts, switch, sign out), Children & devices (Pair a child phone, Rename, Remove confirmed by typing the phone's name), Notifications (Windows alerts), Start-up (start with Windows, close to tray), Firebase project, Updates (other versions: upgrade / downgrade), About Us | `devices`, `pairingCodes` |
| 8 | Windows alerts for every signed-in account: new SMS, missed / rejected call, battery below 15%, phone silent for 24 h | listeners on `devices`, `sms`, `calls` |
| 11 | **Contact names (1.17.0):** Kavach Kid uploads the child's phone contacts (normalised number → name) to `devices/{childId}/contacts/book`; the parent apps show the name beside the number in Calls (a new **Contact Name** column) and SMS (thread list, conversation header, All messages), or `–` when there's no match. Needs the Contacts permission on the child's phone. Your own Google contacts are a later fallback (with Google sign-in). | `devices/{childId}/contacts/book` |
| 10 | **Day groups + search (1.16.0):** Calls and both SMS views (Conversations, All messages) group entries into collapsible day sections — Today, Yesterday, This week, Previous week, This month, Older (Today open by default, each with a count, SrNo. restarts per group). A search box filters the current view by number / contact / message text. | `calls`, `sms` |
| 9 | **Copy codes (1.15.0, was Copy OTP in 1.14.0):** every code-like token in an SMS — OTP, reference, application or registration number, digits or alphanumeric (e.g. `965365`, `TYUD6365`) — gets its own 📋 button in both the Conversations and All views; a single message can show several. Clicking copies **just that code** and shows a "Copied" toast. A "code" is a letters/digits token, 4–10 chars, with ≥1 digit; amounts, dates, times and long phone/tracking numbers are skipped. Detection and copy are entirely on the PC. | `devices/{childId}/sms` |

## First run on a PC

1. Install `KavachDesktop_Setup_x.y.z.exe` (or run the portable `KavachDesktop_x.y.z.exe`).
2. Sign in with the parent account (Firebase Authentication -> **Email/Password** must be enabled).

The Firebase project is compiled in: CI writes `firebase-config.json` from the `KAVACH_DESKTOP_CONFIG` secret at build time (a dev build reads the copy in the repo). A Firebase **web** config is not a secret, so it can also just be committed.

## Locate now — how the phone answers

The button writes a `commands` document (`type: locate`, `status: pending`). Kavach Kid
watches for pending requests itself (no server or push needed): in Real-time mode it
answers within seconds; in No-notification mode within 15 minutes, or when the app is
opened. A failure comes back with a reason (location off, no permission, no fix in 30 s).

## Testing against local emulators (development only)

`KAVACH_EMULATOR=1 npm start` (unpackaged runs only) points the app at the Firebase Auth
(127.0.0.1:9099) and Firestore (127.0.0.1:8080) emulators. The page's Content-Security-Policy
must also allow those two addresses for that test run; the shipped app never connects to them.

## Develop

```bash
npm ci
npm test              # unit tests for formatting, pairing codes, config parsing
npm start             # bundle the renderer and open the app
npm run dist          # build dist/KavachDesktop_<version>.exe (on Windows)
```

| File | Role |
|------|------|
| `src/main.js` | Window, single instance, Firebase config file, map-tile request headers |
| `src/preload.js` | The only bridge to the page (config + version) |
| `src/renderer/app.js` | Firebase Auth + Firestore listeners, feeds, pairing, Locate now, map |
| `src/shared/format.js` | Pure formatting + pairing helpers (tested) |
| `src/shared/config.js` | Firebase web-config parser (tested) |

See [`../../docs/DESIGN.md`](../../docs/DESIGN.md).
