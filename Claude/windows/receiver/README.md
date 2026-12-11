# Kavach Desktop — Windows Receiver (parent's PC)

Parent app for Windows. Part of the **first release** together with Kavach Kid
(Android sender).

**Stack:** Electron · Firebase Web SDK (Auth, Firestore) · Leaflet + OpenStreetMap

**App id:** `com.krishna.kavach.desktop` · **Version:** same as `Claude/VERSION` (all Kavach apps share one version) · **Delivery (64-bit):** installer `windows-x64/KavachDesktop_<version>.exe` (per-user, no admin needed; Start menu + desktop shortcut; choose the folder) **or** portable `portable/KavachDesktop_<version>.exe` (runs without installing). Both keep the same settings and sign-in.

## What 1.0.0 does

| SrNo. | Feature | Source in Firestore |
|-------|---------|---------------------|
| 1 | Email + password sign-in (same parent account as the phone apps) | Firebase Auth |
| 2 | Pairing code (6 characters, no look-alikes), retired once a child pairs | `pairingCodes/{code}` |
| 3 | Child picker, battery level / charging, last seen | `devices/{childId}` |
| 4 | Live SMS: **Conversations** (contacts on the left, chat bubbles on the right; received left, sent right) or **All messages** feed | `devices/{childId}/sms` |
| 4a | Duplicate pairing merge: the same phone paired again → old entry's history moves into the new one, old entry deleted (automatic) | `devices/{childId}` |
| 4b | Updates: checks the public `kavach-releases` feed at start and every 6 h; top-right **Update to vx.y.z** button only when newer (installer → runs new installer; portable → new exe beside the old one, restarts into it) | `latest.json` |
| 5 | Live call log (type, number, duration, time) | `devices/{childId}/calls` |
| 6 | Locate now + map (latest fix with accuracy circle, last 20 fixes) | `devices/{childId}/commands`, `locations` |

## First run on a PC

1. Firebase console → Project settings → Your apps → **Add app → Web**, then copy the `firebaseConfig` object.
2. Start `KavachDesktop_1.0.1.exe` and paste the config (saved once per PC in the app's data folder).
   Alternative: put it as `firebase-config.json` next to the `.exe`.
3. Sign in with the parent account (Authentication → **Email/Password** must be enabled).

## Locate now — how the phone is woken

The button writes a `commands` document (`type: locate`, `status: pending`). Kavach Kid
answers when it receives the FCM wake-up push for that command. Something has to send
that push — see the open decision in the PR / issue for this release.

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
