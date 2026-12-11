# Kavach — Firebase backend

> **Independent Firebase backend in main.** These rules are used by the Kotlin sender/receiver and Electron Windows app when deployed with real Firebase configuration. They are **not** used by the separate Java Android/Python Windows beta, which has an HTTPS relay. The two deployments cannot share pairing credentials or data directly.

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

## Security model (summary)

See [`../docs/FIREBASE_SECURITY_LEGACY.md`](../docs/FIREBASE_SECURITY_LEGACY.md) for the full write-up.

- Every read and write requires authentication.
- A device record (`devices/{childId}`) stores `ownerUid` (parent) and `deviceUid` (child phone).
- The owning parent and the child device can read the device record; only the owning parent reads its telemetry.
- The device can bind `ownerUid` once during pairing; paired identities are immutable thereafter.
- A signed-in user can look up a pairing code by exact id; listing codes is denied, and only the owning parent can write them.
- Only the child device writes telemetry.
- The parent creates locate commands; the child updates them to `done`.
