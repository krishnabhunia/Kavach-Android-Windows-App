# Kavach Family — Android Receiver (parent's phone)

> **Independent Kotlin/Firebase app from main.** This directory contains actual source code, not just a scaffold. It is retained and validated alongside the Java Android/Python Windows HTTPS implementation from PR #3. It is **not** packaged with the current HTTPS beta; its pairing and backend are not interchangeable with that beta.


Shows the child's live feed, a map with on-demand location, and a "Locate now"
button. Built in slices; **slice 1 (1.0.0) is the SMS feed only**.

**Stack:** Kotlin · Firebase (Auth, Firestore)

**Package:** `com.krishna.kavach.family`

## Slice status

| SrNo. | Slice | What it does | Status |
|-------|-------|--------------|--------|
| 1 | Sign-in | Email + password parent account (sign in / create account / sign out) | 1.0.0 |
| 2 | Pairing | Generates a 6-character code at `pairingCodes/{code}`; retired once a child pairs | 1.0.0 |
| 3 | SMS feed | Live list from `devices/{childId}/sms`, newest first, per selected child | 1.0.0 |
| 4 | Calls + battery | Live call log and battery/charging | Later |
| 5 | Map + Locate now | `commands` doc → returned fix on a map | Later |
| 6 | FCM | Instant pushes | Later |

## Build

1. Firebase console → Project settings → **Add app → Android**, package
   `com.krishna.kavach.family`, download `google-services.json`.
2. Put it in `android/receiver/app/` (replacing the CI placeholder), then run
   `git update-index --skip-worktree android/receiver/app/google-services.json`.
3. Authentication → Sign-in method → **Email/Password** must be enabled.
4. Open `android/receiver` in Android Studio and run on the parent's phone.

See [`../../docs/DESIGN.md`](../../docs/DESIGN.md).
