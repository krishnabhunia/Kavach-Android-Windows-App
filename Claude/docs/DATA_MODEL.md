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

- Only records with the **same `hwId`** (Android ID — unchanged by a reinstall)
  are one phone: every older record merges into the newest `pairedAt`. Only the
  server sets `pairedAt` (at pairing; the rules then lock it), so a phone cannot
  make its record look newer; a record without it counts as oldest. `hwId` is
  fixed once set. Records without `hwId` (from before Kavach Kid 1.6.0) are never
  merged automatically — a model-name match cannot prove it is the same phone.

Merging:

1. Re-read the target from the server; stop if it is gone or itself has `mergedInto`.
2. Mark the source `mergedInto = <target>`.
3. For `sms`, `calls`, `locations`, page by page: server read → ids already in
   the target must hold **identical** data (else the merge stops and the old
   record is kept — a record the new install wrote never replaces real history)
   → copy the rest with `mergedFrom = <source>` → re-check the target (as in 1)
   → delete the copied page from the source.
4. Delete the source record.

If the target changes mid-way (another parent app is merging it into a newer
pairing), the page is not deleted from the source, so no history is stranded;
the next run copies it to the right record. Safe to interrupt and re-run.
`commands` are not moved.
