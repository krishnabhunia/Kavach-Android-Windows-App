# Historical Firebase security design (reference only)

This document retains the earlier `main` branch's Firebase security model. It does **not** describe the active Kavach Java/Python/HTTPS beta. For the active design, read [SECURITY.md](SECURITY.md).

---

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
| Child device | `devices/{childId}.deviceUid` | Read its own device record; bind parent once during pairing; write telemetry; update commands to done |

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
- `deviceUid` is immutable. `ownerUid` may be set once, by the device, during first-time pairing; immutable thereafter.
- `pairingCodes/{code}` allows a signed-in user to `get` a code by its exact id. Listing/enumeration is denied; only the owning parent may write the code.
- Telemetry (`sms`, `calls`, `locations`) writable only by `deviceUid`, readable only by `ownerUid`.
- `commands` creatable by the parent, updatable by the child.
- No client deletes of device records, telemetry or commands; the owning parent may delete pairing codes.

## Data handling notes

- Telemetry is tied to a single paired device subtree; one family's data is
  never readable by another account.
- Secrets (`google-services.json`, service-account keys, keystores) are
  git-ignored and never committed.

## Hardening backlog

- Rules unit tests (`@firebase/rules-unit-testing`).
- App Check to limit backend access to genuine app builds.
- Retention / TTL policy for old telemetry.

## Location command completion

The preserved Kotlin sender leaves a locate command pending when no location fix is available or the Firestore write fails. It marks the command done only after the location write succeeds. These main-branch fixes remain reference-only and do not change the current HTTPS clients.
