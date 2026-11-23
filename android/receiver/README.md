# Kavach Family — Android Receiver (parent's phone)

> **Legacy scaffold — not the current build.** The Android receiver included in the current beta is built from [`android/app/`](../app/), not this planned Kotlin/Firebase design.

Shows the child's live feed (SMS, calls, battery/charging), a map with on-demand
location, and a "Locate now" button.

**Stack:** Kotlin · Firebase (Firestore, Auth, Messaging) · Maps

**Package:** `com.krishna.kavach.family`

## Planned components

| Module | Role |
|--------|------|
| Live feed | Firestore listeners on sms/calls + battery events |
| Map | Latest + historical locations |
| Locate | Write a `commands` doc → show returned fix |
| FCM service | Receive instant pushes |
| Pairing | Generate pairing code |

Code lands in Phase 4. See [`../../docs/DESIGN.md`](../../docs/DESIGN.md).
