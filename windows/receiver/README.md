# Kavach Desktop — Windows Receiver (parent's PC)

> **Legacy scaffold — not the current build.** The active receiver uses Python/PySide6 and lives in [`windows/app.py`](../app.py); this is an older Electron/Firebase plan.

Desktop app showing the same live feed, map and "Locate now" as the Android
receiver. Uses Firestore real-time listeners — no FCM needed on desktop.

**Stack:** Electron · Firebase Web SDK · Leaflet/Maps

**App id:** `com.krishna.kavach.desktop`

## Planned components

| Module | Role |
|--------|------|
| `main.js` | Electron window, tray icon, auto-start |
| `firebase.js` | Auth + Firestore `onSnapshot` listeners |
| `feed.js` | Live SMS + call + battery stream |
| `map.js` | Latest + history pins |
| `locate.js` | Write command doc, await location |
| `notifier.js` | Desktop toast on new events |

Code lands in Phase 5. See [`../../docs/DESIGN.md`](../../docs/DESIGN.md).
