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
| 12 | **Calls: type filter, column widths, Copy table (1.21.0):** three tick chips, **Incoming**, **Outgoing**, **Missed**, each with a count, show any mix of call types; the line between two column headings can be dragged with the mouse; **Copy table** copies the table as it is on screen. Details below. | `calls` (display only; widths are kept on this PC) |
| 9 | **Copy codes (1.15.0, was Copy OTP in 1.14.0):** every code-like token in an SMS — OTP, reference, application or registration number, digits or alphanumeric (e.g. `965365`, `TYUD6365`) — gets its own 📋 button in both the Conversations and All views; a single message can show several. Clicking copies **just that code** and shows a "Copied" toast. A "code" is a letters/digits token, 4–10 chars, with ≥1 digit; amounts, dates, times and long phone/tracking numbers are skipped. Detection and copy are entirely on the PC. | `devices/{childId}/sms` |

## Live tracking (1.19.0) and what 1.20.0 fixed

| SrNo. | Behaviour | Since |
|---|---|---|
| 1 | **Start tracking** writes a `commands` document (`type: track`); Kavach Kid captures a fix every 60 s for the chosen time. Needs **Kavach Kid 1.19.0 or later** on the phone. | 1.19.0 |
| 2 | The toolbar and **Children & devices** show which Kavach Kid the phone runs (`Kavach Kid 1.20.0`, or `Kavach Kid older than 1.20.0` when it reports nothing). | 1.20.0 |
| 3 | No answer after 1 minute → the status line says why (Kid too old / phone offline). A request the phone never answers is given up after its duration + 15 minutes and the button returns to **Start tracking**; Kavach Kid also refuses to start such a stale request later. | 1.20.0 |
| 4 | **Stop tracking** refused by Firebase → the message says to publish `firestore.rules` (steps in [`../../firebase/README.md`](../../firebase/README.md)). | 1.20.0 |
| 5 | The duration dropdown always shows the duration of the request that is running. | 1.20.0 |
| 6 | The path is drawn per journey: fixes more than 6 hours apart are not joined, and "path" counts only the journey of the latest fix. | 1.20.0 |
| 7 | The map no longer draws over the Settings panel; an error no longer follows you to another tab; **Released on** is the build date, not the install date. | 1.20.0 |

### Device checklist (only a real PC + phone can prove these)

| SrNo. | Check | Expected |
|---|---|---|
| 1 | Open Settings while on the Location tab | Settings panel fully visible, About Us readable, map behind it |
| 2 | About Us | "Released on" = the day the release was built |
| 3 | Toolbar, before the phone is updated | "Kavach Kid older than 1.20.0" |
| 4 | Toolbar, after Kavach Kid 1.20.0 is installed and opened once | "Kavach Kid 1.20.0" |
| 5 | Start tracking with an old Kid on the phone | After 1 minute: hint to update Kavach Kid |
| 6 | Rules published, press Stop tracking | "Stop sent · waiting for the phone", no red message |
| 7 | Location tab with an old far-away fix | No dashed line to it; "path" is the local journey only |

## Calls: type filter, column widths, Copy table (1.21.0)

Design CF1, option B. Display only: nothing new is read from or written to Firestore.

| SrNo. | Part | How it works |
|---|---|---|
| 1 | Filter | Chips **Incoming**, **Outgoing**, **Missed**, all ticked when the app opens (the filter is not remembered, so a hidden filter can never hide calls after a restart). Tick any mix. |
| 2 | What counts as Missed | Every call that was not answered: Missed, Rejected, Blocked, Voicemail (and a type Kavach does not know). The **Type** column still shows the exact word; all of them are red. |
| 3 | Counts | Each chip counts the calls of its type after the search, so the three numbers add up to what the search left. |
| 4 | With the search and the day groups | Search and filter both apply. Day-group counts and SrNo. follow the rows shown; groups keep their open / closed state. |
| 5 | Column widths | Drag the line between two headings (the pointer becomes a left-right arrow). Only that column changes; minimum 60 px. Double-click a line: the column fits its longest value on screen. Keyboard: Tab to a line, then the left / right arrow keys move it 10 px. |
| 6 | Time column | The last column has no line: it takes the width that is left. When the columns are wider than the window, the panel scrolls sideways. |
| 7 | Remembered | Widths are kept on this PC (`kavach.calls.colWidths`). **Reset columns** (shown only after a width was changed) returns to the default layout. Until a line is dragged the table is laid out exactly as before 1.21.0. |
| 8 | Copy table | Copies what is on screen: the headings, every day title, and the rows of the days that are open, after filter and search. The clipboard gets tab-separated text (Notepad, chats, mail) and an HTML table whose cells are marked as text, which Excel takes first, so `+91...` keeps its plus and a name starting with `=` is not run as a formula. |

Rules and tests: `src/shared/callstable.js`, `test/callstable.test.js`, `test/ui-gates.test.js`.

### Device checklist for 1.21.0 (only a real PC can prove these)

| SrNo. | Check | Expected |
|---|---|---|
| 1 | Untick Incoming and Outgoing | Only Missed / Rejected rows; day counts drop; SrNo. starts at 1 in each day |
| 2 | Untick all three | "Tick Incoming, Outgoing or Missed to see calls." |
| 3 | Type in the search box with a chip unticked | Both apply; chip counts follow the search |
| 4 | Drag the line after Contact Name | Only Contact Name changes; **Reset columns** appears |
| 5 | Double-click the line after Number | Number fits its longest value |
| 6 | Close and open Kavach Desktop | Widths are the same |
| 7 | Reset columns | Table as before the drag; the link disappears |
| 8 | Copy table, paste into Excel | One value per cell; numbers keep the `+`; closed days show only their title |
| 9 | Copy table, paste into Notepad | Tab-separated lines |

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
