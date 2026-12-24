# Kavach — Firestore data model

One Firestore database backs all three apps. Everything hangs off a single
device record keyed by `childId`.

## Collections

| Path | Fields | Written by | Read by |
|------|--------|-----------|---------|
| `devices/{childId}` | `name` (phone model, set by Kavach Kid), `alias` (the parent's rename; Kavach Kid never writes it), `ownerUid`, `deviceUid`, `hwId` (Android ID), `pairedAt`, `fcmToken`, `lastSeen`, `battery`, `appVersion` (Kavach Kid's own version, written with every heartbeat from 1.20.0; absent = an older Kid), and from 1.24.0 the exact build with it: `appVersionCode`, `appBuild` (`1.24.0`, or `1.24.0-beta.412` for a pull-request build), `appChannel` (`release` / `beta`), `appBuiltOn` (dd-MMM-yyyy), and `appUpdatedAt` (when the phone changed to this version; written right after an update) | Child + Parent | Parent |
| `devices/{childId}/sms/{id}` | `address`, `body`, `type` (in/out), `ts` | Child | Parent |
| `devices/{childId}/calls/{id}` | `number`, `type` (in/out/missed), `duration`, `ts` | Child | Parent |
| `devices/{childId}/locations/{id}` | `lat`, `lng`, `accuracy`, `ts`, `cmdId` (the request it answers), `fixAgeSec` (only when an older last-known fix was used), `track` (true for a live-tracking fix) | Child | Parent |
| `devices/{childId}/commands/{id}` | `type` ("locate" or "track"), `requestedAt`. **locate:** `status` (pending / done / failed), `reason` (when failed: no_permission, location_off, no_fix, expired, write_failed), `answeredAt`. **track:** `durationMin`, `intervalSec`, `status` (pending → running → done / stopped / superseded; `stop` = the parent asked to end it; `expired` = the phone did not start it within `durationMin` + 15 min), `startedAt`, `endedAt` | Parent (create, set `status: stop`, delete on Remove) / Child (update) | Both |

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
| 2 | Child | Kavach Kid sees the pending request itself — no server or push (free plan): the Real-time service listens and answers in seconds; the 15-minute job and opening the app answer anything still pending |
| 3 | Child | One high-accuracy fix within 30 s (else the last known fix, with `fixAgeSec`) → writes `locations/{id}` → sets the command `done`; or sets `failed` + `reason`. Requests over an hour old are closed as `expired` |
| 4 | Parent | Listener on the command shows done / why it failed; listener on `locations` shows the new pin |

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

## Removing a phone

Settings › Children & devices › Remove (the parent types the phone's name to confirm). The parent
app deletes the phone's `sms`, `calls`, `locations` and `commands` (batches of
10 deletes, well inside Firestore's 20 rule look-ups per batch) and then the
device record. Deleting `commands` needs the 1.11.0 rules; with older published
rules that step is skipped (a leftover request under a removed phone is
unreadable) so Remove still completes. Kavach Kid notices (its own record now reads as denied), stops
uploading SMS and calls, registers itself again without an owner and shows
"Not paired". A new pairing starts like a fresh install (only the last 24 h of
sent SMS), never the gap.

## Several parent accounts on one device

Kavach Family and Kavach Desktop can keep several email accounts signed in;
each uses its own named Firebase app (its own sign-in). One is shown at a time
(switch from the top bar); alerts come from all of them. Nothing about this is
stored in Firestore.
