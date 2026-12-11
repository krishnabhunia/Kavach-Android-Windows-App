# Kavach — Firestore data model

One Firestore database backs all three apps. Everything hangs off a single
device record keyed by `childId`.

## Collections

| Path | Fields | Written by | Read by |
|------|--------|-----------|---------|
| `devices/{childId}` | `name`, `ownerUid`, `deviceUid`, `hwId` (Android ID), `pairedAt`, `fcmToken`, `lastSeen`, `battery` | Child + Parent | Parent |
| `devices/{childId}/sms/{id}` | `address`, `body`, `type` (in/out), `ts` | Child | Parent |
| `devices/{childId}/calls/{id}` | `number`, `type` (in/out/missed), `duration`, `ts` | Child | Parent |
| `devices/{childId}/locations/{id}` | `lat`, `lng`, `accuracy`, `ts` | Child | Parent |
| `devices/{childId}/commands/{id}` | `type` ("locate"), `status`, `requestedAt` | Parent (create) / Child (update) | Both |

## The `battery` field

Stored on the device record and updated in place (not a collection):

```json
"battery": {
  "level": 82,
  "charging": true,
  "ts": 1731600000000
}
```

| Trigger | Sender action |
|---------|---------------|
| Plugged in / unplugged | `ACTION_POWER_CONNECTED` / `ACTION_POWER_DISCONNECTED` → update field |
| Level change | `ACTION_BATTERY_CHANGED` → update field (throttled per % drop) |

Receivers read it live via a Firestore listener on the device doc — no request needed.

## The locate command loop

| Step | Actor | Action |
|------|-------|--------|
| 1 | Parent | Create `commands/{id}` → `{ type: "locate", status: "pending" }` |
| 2 | Backend | Cloud Function (or Firestore trigger) sends high-priority FCM to `fcmToken` |
| 3 | Child | FCM wakes app → gets a fix → writes `locations/{id}` → sets command `done` |
| 4 | Parent | Listener on `locations` shows the new pin |

## Pairing

A parent generates a pairing code; the child enters it once. This binds
`devices/{childId}.ownerUid` to the parent account and
`devices/{childId}.deviceUid` to the child device's auth uid. From then on the
security rules (see [`SECURITY.md`](SECURITY.md)) enforce the relationship.

## Duplicate pairing merge

Pairing the same phone again (reinstall, cleared data) creates a new
`devices/{childId}` record. Kavach Family and Kavach Desktop find duplicates
automatically and merge them (`merge.js` / `DeviceMerge.kt`, same rules):

1. Same `hwId` → every older record merges into the newest (`pairedAt`, else `lastSeen`).
2. Records from before `hwId` existed merge only into the single same-`name`
   phone that was paired after the old record last reported; anything
   ambiguous is left alone.

Merging copies `sms`, `calls`, `locations` page by page into the new record
(same doc ids, `mergedFrom` = old childId, ids already present are skipped),
deletes each copied page from the old record, then deletes the old record.
It is safe to interrupt and re-run. `commands` are not moved.
