# Kavach Kid — Android Sender (child's phone)

> **Independent Kotlin/Firebase app from main.** This directory contains actual source code, not just a scaffold. It is retained and validated alongside the Java Android/Python Windows HTTPS implementation from PR #3. It is **not** packaged with the current HTTPS beta; its pairing and backend are not interchangeable with that beta.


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

The Kotlin capture and pairing source code has advanced beyond this original component plan; inspect the code and CI tests for implemented behavior. See [`../../docs/DESIGN.md`](../../docs/DESIGN.md).
