# Kavach — Firebase backend

Shared backend for all three apps. Nothing here is app-specific.

## Contents

| File | Purpose |
|------|---------|
| `firestore.rules` | Security rules — who can read/write each path |
| `firestore.indexes.json` | Composite indexes for the telemetry queries |

## Services used

| Service | Used for |
|---------|----------|
| Firestore | Device record, telemetry (sms/calls/locations), commands |
| Authentication | Each parent account and each child device gets a uid |
| Cloud Messaging (FCM) | Push to parent phone; wake child phone for a locate request |

## Deploy

Deployment is wired by [`../firebase.json`](../firebase.json) at the repo root,
which maps these files to the Firestore rules and index targets.

```bash
npm install -g firebase-tools
firebase login
firebase use <your-project-id>   # select the Firebase project
firebase deploy --only firestore:rules,firestore:indexes
```

Note: `firestore.indexes.json` holds only genuine composite indexes (currently
`commands`). Single-field ordering (e.g. `sms`/`calls`/`locations` by `ts`) is
served by Firestore's automatic single-field indexes — listing those as
composite indexes would be rejected on deploy.

## Publish the rules after every change to `firestore.rules` (Krishna)

The apps run against the rules **live in Firebase**, not the file in this repo. When a
release changes `firestore.rules`, the new feature is refused ("permission denied by
Firestore rules") until the file is published. Known case: **Stop tracking** needs the
rules from 1.19.0.

Without any tools, in the browser:

1. Open the [Firebase console](https://console.firebase.google.com/) → project **kavach-9de0c**.
2. **Firestore Database** → **Rules** tab.
3. Open [`firestore.rules`](firestore.rules) in this repo → **Raw** → select all → copy.
4. In the console, select all the existing text, paste, and click **Publish**.
5. In Kavach Desktop press **Stop tracking** again: the red message must not come back.

Or with the CLI: the **Deploy** block above.

## Security model (summary)

See [`../docs/SECURITY.md`](../docs/SECURITY.md) for the full write-up.

- Every read and write requires authentication.
- A device record (`devices/{childId}`) stores `ownerUid` (parent) and `deviceUid` (child phone).
- Only the owning parent reads a device and its telemetry.
- Only the child device writes telemetry.
- The parent creates locate and track commands; the child updates them. The parent may change one thing on a command: set a track's `status` to `stop`.
