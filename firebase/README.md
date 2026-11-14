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

```bash
npm install -g firebase-tools
firebase login
firebase deploy --only firestore:rules,firestore:indexes
```

## Security model (summary)

See [`../docs/SECURITY.md`](../docs/SECURITY.md) for the full write-up.

- Every read and write requires authentication.
- A device record (`devices/{childId}`) stores `ownerUid` (parent) and `deviceUid` (child phone).
- Only the owning parent reads a device and its telemetry.
- Only the child device writes telemetry.
- The parent creates locate commands; the child updates them to `done`.
