# Kavach Kid — Android Sender (child's phone)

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

## Updates (1.10.0)

The main screen has an **Updates** section: "Check for updates daily" (on by default) and a
"Check for updates" / "Update to x.y.z" button. The APK comes from the public `kavach-releases`
repo, is SHA-256 checked, and is installed through Android's installer (allow "Install unknown
apps" for Kavach Kid the first time). In the no-notification sync mode the daily check stays silent.
