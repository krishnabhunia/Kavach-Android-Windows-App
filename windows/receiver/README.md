# Kavach Desktop — Windows Receiver (parent's PC)

Parent app for Windows. Part of the **first release** together with Kavach Kid
(Android sender).

Since 1.25.0 the same code is also **Kavach Desktop for macOS** (Apple silicon). What
the Mac does differently, how to install it and how it updates itself is in
[`../../macOS/README.md`](../../macOS/README.md); the Mac-only code is `src/mac.js` and
`src/shared/mac.js`. Nothing on Windows changed with it.

**Stack:** Electron · Firebase Web SDK (Auth, Firestore) · Leaflet + OpenStreetMap

**App id:** `com.krishna.kavach.desktop` · **Version:** same as `VERSION` (all Kavach apps share one version) · **Delivery (64-bit):** installer `windows-x64/KavachDesktop_<version>.exe` (per-user, no admin needed; Start menu + desktop shortcut; choose the folder) **or** portable `portable/KavachDesktop_<version>.exe` (runs without installing). Both keep the same settings and sign-in.

## Desktop features

| SrNo. | Feature | Source in Firestore |
|-------|---------|---------------------|
| 1 | Email + password sign-in (same parent account as the phone apps). The Firebase project is **baked into the build** (`firebase-config.json`); there is no first-run config screen and no way to change the project. | Firebase Auth |
| 2 | Pairing code (6 characters, no look-alikes), retired once a child pairs | `pairingCodes/{code}` |
| 3 | Child picker, battery level / charging, last seen | `devices/{childId}` |
| 4 | Live SMS: **Conversations** (contacts on the left, chat bubbles on the right; received left, sent right) or **All messages** feed | `devices/{childId}/sms` |
| 4a | Duplicate pairing merge: the same phone paired again → old entry's history moves into the new one, old entry deleted (automatic) | `devices/{childId}` |
| 4b | Updates (automatic since 1.24.0): Settings › Updates has a tick box **Update automatically**, ticked by default. Ticked: the main process checks the update feed in this repo's own GitHub Releases (release `claude-feed`) once a day, downloads a newer full release in the background and installs it with no wizard while the window is hidden, minimised or unused for 5 minutes; a beta is never installed. Unticked: nothing by itself; "Check for updates", then the top-right **Update to vx.y.z** button (installer → runs new installer; portable → new exe beside the old one, restarts into it), and Other versions. An install for all users keeps the button, because Windows asks for an administrator | `latest.json` |
| 4c | The child's exact Kavach Kid (1.24.0): the toolbar and Children & devices show only the version, "Kavach Kid 1.24.0" or a beta's own name ("Kavach Kid 1.25.0-beta.412"). It is red and bold when it is not the latest (older than the newest full release; a beta whose number is not above that release; a Kid older than 1.20.0), otherwise the default colour. Pointing at a red one names the newest release; Children & devices adds build, built date, "updated itself on" and, for a red one, "newest release is x.y.z" | `devices/{child}.appVersion`, `appBuild`, `appChannel`, … |
| 5 | Live call log (type, number, duration, time) | `devices/{childId}/calls` |
| 6 | Locate now + map (latest fix with accuracy circle, last 20 fixes); shows why a phone could not answer | `devices/{childId}/commands`, `locations` |
| 7 | ⚙ **Settings** panel (1.11.0): Accounts (several email accounts, switch, sign out), Children & devices (Pair a child phone, Rename, Remove confirmed by typing the phone's name), Notifications (Windows alerts), Start-up (start with Windows, close to tray), Firebase project, Updates (other versions: upgrade / downgrade), About Us | `devices`, `pairingCodes` |
| 8 | Windows alerts for every signed-in account: new SMS, missed / rejected call, battery below 15%, phone silent for 24 h | listeners on `devices`, `sms`, `calls` |
| 11 | **Contact names (1.17.0):** Kavach Kid uploads the child's phone contacts (normalised number → name) to `devices/{childId}/contacts/book`; the parent apps show the name beside the number in Calls (a new **Contact Name** column) and SMS (thread list, conversation header, All messages), or `–` when there's no match. Needs the Contacts permission on the child's phone. Your own Google contacts are a later fallback (with Google sign-in). | `devices/{childId}/contacts/book` |
| 10 | **Day groups + search (1.16.0):** Calls and both SMS views (Conversations, All messages) group entries into collapsible day sections — Today, Yesterday, This week, Previous week, This month, Older (Today open by default, each with a count, SrNo. restarts per group). A search box filters the current view by number / contact / message text. | `calls`, `sms` |
| 12 | **Calls (1.22.0)** offers one-click filters, adjustable widths for all six columns and a count on **Copy table**. | Existing call history and local width settings |
| 13 | **Map lines (1.23.0):** live tracking joins every point of its session (Start → Stop, solid blue); Locate now draws one dashed arc from the last ping to the new fix and replaces it on the next Locate now; older fixes are grey dots. | `devices/{childId}/locations` (`cmdId`, `track`) |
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
| 4 | Toolbar, after Kavach Kid 1.20.0 is installed and opened once | "Kavach Kid 1.20.0"; since 1.24.0 in red when a newer full release is known |
| 5 | Start tracking with an old Kid on the phone | After 1 minute: hint to update Kavach Kid |
| 6 | Rules published, press Stop tracking | "Stop sent · waiting for the phone", no red message |
| 7 | Location tab with an old far-away fix | No dashed line to it; "path" is the local journey only |

## Where versions are shown (1.24.0)

| SrNo. | Place | Shows |
|---|---|---|
| 1 | Window title | "Kavach Desktop 1.24.0"; on a test (pull-request) build the full name, "Kavach Desktop 1.24.0-beta.95" |
| 2 | Settings › Updates, first line | "Kavach Desktop 1.24.0 · Release · Installer" (or "· Beta", "· Portable"; on the Mac "· Mac app") |
| 3 | Main window, beside the name | nothing (removed in 1.24.0; the window title is the place) |
| 4 | Settings › About Us | no version (removed in 1.24.0); "Released on dd-MMM-yyyy" stays, and the feedback mail still names the exact build |
| 5 | The child's Kavach Kid | see row 4c of the feature table above |

## Location map lines (1.23.0)

[KL-r1](../../docs/designs/KL-r1.html), approved with the recommended defaults Q1–Q6 (issue #81).

| SrNo. | Mode | What the map joins | Distance line |
|---|---|---|---|
| 1 | Live tracking (running) | Every point of this session, oldest → newest: solid blue line, a dot per fix (up to 300), green **S** at the start, red pulsing latest pin | `📍 43 m from the previous point · path 2.4 km since …` |
| 2 | Tracking stopped / time up | The same trail, faded, with a red ■ at the last point. Stays until the next Locate now, Start tracking or a child switch | `🧭 Trip 3.1 km · 10:05 → 10:42 (37 min)` |
| 3 | Locate now | One dashed red arc with an arrow, last ping → new fix, labelled "distance · gap". Pressing Locate now again replaces it | `📍 2.2 km from the last ping (10:42) · 47 min apart` |
| 4 | Locate now during tracking | One more point on the trail; no separate arc | as in 1 |
| 5 | New fix within the last ping's accuracy circle | No line | `📍 Same place as 10:42 (within 20 m)` |
| 6 | First location ever | Pin only | `📍 First location for this phone` |
| 7 | Anything older | Grey dots, never joined | — |

- The trail is read by its own query (`locations` where `cmdId` = the session, up to 2000 points), so an 8 h or 24 h session is drawn whole. Equality only, so no new Firestore index and no rules change. If that query fails, the trail falls back to the latest 20 fixes and the failure is logged.
- Gaps longer than 6 hours inside a session still break the line.
- Logic: `src/shared/mapmodel.js` (tested in `test/mapmodel.test.js`); arc shape: `arcPoints` in `src/shared/geo.js`; Leaflet drawing: `src/renderer/mapdraw.js`.

### Device checklist (only a real PC + phone can prove these)

| SrNo. | Check | Expected |
|---|---|---|
| 1 | Start tracking for 15 min and walk | Blue line grows from **S** to the red pin about once a minute; readout shows step and path |
| 2 | Press Stop tracking | Trail fades, red ■ at the last point, readout `🧭 Trip …` |
| 3 | Press Locate now | Trail gone; one dashed arc from the last tracked point to the new pin with "distance · gap" |
| 4 | Move, press Locate now again | Earlier arc gone; arc from the previous pin to the new one |
| 5 | Press Locate now twice without moving | No line; readout "Same place as …" |
| 6 | Start an 8 h track, restart Kavach Desktop after 30 min | Whole trail back, more than 20 points |
| 7 | Press Locate now while tracking runs | The fix joins the trail, no arc |
| 8 | Switch to another child and back after a finished track | No trail, pins only; the next Locate now draws an arc |

## Calls on Windows (1.22.0)

[KC-A-r1, option A](../../docs/designs/KC-A-r1.html) uses the latest 200 calls already loaded for the selected phone.

- **All calls** includes every call type. **Incoming**, **Outgoing** and **Missed** select one type at a time. Rejected, blocked and voicemail records appear under All calls.
- Search by contact name, number or type. Search and the selected filter work together. Number searches can span spaces, parentheses and dashes.
- Each date group shows its matching count. Today opens by default. Expanding or collapsing groups changes the visible count. Switching account or child clears the search and filter.
- Drag any heading divider, including the right edge of **Time**. Double-click to fit its visible values. Keyboard users can focus a divider and press Left or Right, hold Shift for larger steps, or press Enter to fit.
- Widths stay on this PC in `kavach.calls.colWidths`. The first five widths from 1.21.0 carry over. **Reset widths** restores automatic sizing.
- **Copy table** shows how many calls will be copied. It copies the six headings once, then full values for calls in expanded groups in display order, including rows below the scroll area. It excludes group labels and collapsed calls. The button is disabled when the count is zero.
- The clipboard gets tab-separated text and an HTML table formatted as text for spreadsheets. No additional Firestore reads or writes are needed.

### Windows checks

1. Compare All calls and Missed on a phone with both missed and rejected calls. Search for part of a name or number and check the counts.
2. Resize Contact Name and Time, restart Desktop, verify the widths, then double-click to fit and reset.
3. Collapse a group and paste **Copy table** into Excel and Notepad. Check the count, full names, leading plus signs, six columns and one header row. Collapse all groups and confirm copying is disabled.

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
