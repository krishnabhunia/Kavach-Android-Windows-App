# Kavach Kid — Android Sender (child's phone)

> **Legacy scaffold — not the current build.** This Kotlin/Firebase proof-of-concept is retained for reference, not packaged. The active Sender lives in [`android/app/`](../app/).

Captures SMS, call log, battery/charging and (on request) location, and
uploads them to Firestore. Transparent status UI.

**Stack:** Kotlin · Firebase (Firestore, Auth, Messaging)

**Package:** `com.krishna.kavach.kid`

## Planned components

| Module | Role |
|--------|------|
| SMS `BroadcastReceiver` | Catch incoming SMS → Firestore |
| CallLog observer | Read a finished call → Firestore |
| Battery `BroadcastReceiver` | Plug/unplug + level change → device doc |
| FCM service | Wake on locate request → one GPS fix → Firestore |
| Pairing | Enter parent's code → bind device |

Code lands in Phases 2–3. See [`../../docs/DESIGN.md`](../../docs/DESIGN.md).
