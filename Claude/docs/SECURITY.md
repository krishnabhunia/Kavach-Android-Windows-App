# Kavach — Security and consent

## Consent model

Kavach is for a parent monitoring their own minor child's device, with the
child's awareness. The child's app (Kavach Kid) shows plainly that monitoring
is active and what is shared. The project does not build or support a hidden /
stealth mode that harvests another person's data without their knowledge —
that would be stalkerware and is unlawful.

## Authentication

Every read and write requires a Firebase Authentication session. Two kinds of
principals:

| Principal | uid stored as | Can |
|-----------|---------------|-----|
| Parent account | `devices/{childId}.ownerUid` | Read the device + telemetry; create locate commands |
| Child device | `devices/{childId}.deviceUid` | Write telemetry; update commands to done |

## Pairing

1. Parent generates a one-time pairing code.
2. Child enters the code in Kavach Kid.
3. The binding sets `ownerUid` (parent) and `deviceUid` (child) on the device record.

After pairing, the Firestore rules enforce that only the owning parent reads the
data and only the child device writes it.

## Firestore rules

See [`../firebase/firestore.rules`](../firebase/firestore.rules). Summary:

- Deny by default.
- `devices/{childId}` readable by `ownerUid` and by the device itself (`deviceUid`), so the child can read its own paired status.
- `deviceUid` is immutable. `ownerUid` may be set once, by the device, during pairing (first-time bind); immutable thereafter — neither side can rewrite the identities later.
- `pairingCodes/{code}` — a signed-in user may `get` a code by its exact id (the code is the shared secret); listing/enumeration is denied. Writable only by the owning parent. The child reads it once to learn `ownerUid`.
- Telemetry (`sms`, `calls`, `locations`) written by `deviceUid`, readable only by `ownerUid`. One exception, for merging a re-paired phone: the parent may **create** (never update) a telemetry record only as an exact copy of the same-id record under its old device record (plus `mergedFrom`), when the parent owns both records, both have the same non-empty `hwId`, and the old record is marked `mergedInto` the new one. A parent can move real history, never invent telemetry.
- `commands` creatable by the parent, updatable by the child (status, reason); deletable only by the owning parent (when it removes the phone).
- Deletes: only the owning parent — the device record, its telemetry and its Locate requests (used by Remove, and to remove the old record after a duplicate-pairing merge).
- Before pairing, the device may update its own fields (FCM token, battery) but may not set `ownerUid` or `pairedAt`; the pairing write must name a non-empty owner and use the server's time.
- A rename is stored as `alias`, which only the owner changes in practice (the device never writes it).

## Data handling notes

- Telemetry is tied to a single paired device subtree; one family's data is
  never readable by another account.
- Secrets (`google-services.json`, service-account keys, keystores) are
  git-ignored and never committed.

## Hardening backlog

- Rules unit tests (`@firebase/rules-unit-testing`).
- App Check to limit backend access to genuine app builds.
- Retention / TTL policy for old telemetry.

## Discreet mode (Kavach Kid, 1.13.0)

Kavach Kid runs as "Device Services" with a neutral icon, a plain status screen, and no permanent notification by default (periodic sync). Settings open via a long-press. This is for a parent monitoring their own minor child's device. Android still exposes the app's granted permissions under Settings -> Apps and lists the app in the full app list; neither can be hidden, and the consent basis is the parent's right to monitor their own minor child.
