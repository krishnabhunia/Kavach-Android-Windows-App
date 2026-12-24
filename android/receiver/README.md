# Kavach Family — Android Receiver (parent's phone)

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
| 4 | SMS conversations | Default **Conversations** view: one row per contact; tap for chat bubbles (received left, sent right); **All** shows the flat feed | 1.7.0 |
| 5 | Duplicate pairing merge | Same phone paired again → the old entry's SMS, calls and locations move into the new one and the old entry is deleted, automatically | 1.9.0 |
| 6 | In-app updates | Tick box **Update automatically** (ticked by default): one check a day and a silent install of a newer full release while Kavach Family is closed (Android 12+; never a beta). Unticked: Check for updates / Update to x.y.z and Other versions by hand, through Android's installer. See `docs/RELEASE.md` | 1.10.0, automatic since 1.24.0 |
| 6b | The child's Kavach Kid version | Children & devices shows only the version, "Kavach Kid 1.24.0" or a beta's own name, red and bold when it is not the latest (same rule as Kavach Desktop), with build, built date, "updated itself on" and, for a red one, "newest release is x.y.z"; the home screen adds "Kid 1.24.0" to the battery line, red when behind. Kavach Family's own version is shown in Settings › Updates only; About Us shows none | 1.24.0 |
| 7 | Settings (⚙) | Accounts (several email accounts, switch from the top bar, sign out only here), Children & devices (pair, rename, remove), Notifications, SMS & history, Updates (other versions: upgrade / downgrade), About Us | 1.11.0 |
| 8 | Calls + Location tabs | Live call log; Locate now with an OpenStreetMap map and "Open in Google Maps" | 1.11.0 |
| 9 | Alerts | New SMS, missed / rejected call, battery below 15%, silent 24 h — every signed-in account, checked every 15 minutes | 1.11.0 |

## Build

1. Firebase console → Project settings → **Add app → Android**, package
   `com.krishna.kavach.family`, download `google-services.json`.
2. Put it in `android/receiver/app/` (replacing the CI placeholder), then run
   `git update-index --skip-worktree Claude/android/receiver/app/google-services.json`.
3. Authentication → Sign-in method → **Email/Password** must be enabled.
4. Open `android/receiver` in Android Studio and run on the parent's phone.

See [`../../docs/DESIGN.md`](../../docs/DESIGN.md).
