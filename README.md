# Kavach

Parent–child device monitoring, built as a small family of apps around one Firebase backend.

A parent can see, from their own phone, a Windows PC or a Mac, their child's phone activity — incoming/outgoing SMS, call log, battery and charging state — and request the phone's current location on demand. Kavach is **transparent by design**: the child's app plainly shows that it is active and what it shares. It is intended for a parent monitoring their own minor child's device, with the child's awareness.

## Apps

| App | Platform | Role | Stack |
|-----|----------|------|-------|
| Kavach Kid | Android | Sender (child's phone) | Kotlin |
| Kavach Family | Android | Receiver (parent's phone) | Kotlin |
| Kavach Desktop | Windows, macOS (Apple silicon, since 1.25.0) | Receiver (parent's PC or Mac) | Electron + Firebase Web SDK |

## Tracked signals

| Signal | Direction | Trigger |
|--------|-----------|---------|
| SMS | child → parent | on receive (push) |
| Calls | child → parent | on call end (push) |
| Battery + charging | child → parent | on plug/unplug + level change (push) |
| Location | parent → child → parent | on parent request (pull) |

## Architecture

Both phones and the PC talk only to **Firebase** — never directly to each other — so they never need to be online at the same time.

- **Firestore** stores the device record, telemetry (SMS, calls, locations) and parent commands.
- **FCM** delivers instant pushes to the parent phone and wakes the child phone for a locate request.
- **Windows and macOS** use Firestore real-time listeners (`onSnapshot`) — no FCM needed on the desktop.

See [`docs/DESIGN.md`](docs/DESIGN.md) for the full design and [`docs/DATA_MODEL.md`](docs/DATA_MODEL.md) for the Firestore schema.

## Repository layout

```
android/
  sender/      Kavach Kid    (child's phone)
  receiver/    Kavach Family (parent's phone)
windows/
  receiver/    Kavach Desktop (Electron) - the one code for Windows and macOS
macOS/         What the Mac build needs on top: icon, disk-image script, checks
firebase/      Firestore security rules + indexes (shared backend)
docs/          Design, data model, security notes
```

## Status

Design phase. This repository currently holds the design, the Firebase backend definition, and the folder scaffold. App code lands in follow-up pull requests, one per app.

| Phase | Scope |
|-------|-------|
| 1 | Firebase project + security rules + data model *(this PR)* |
| 2 | Kavach Kid — GPS sender |
| 3 | Kavach Kid — SMS + call + battery capture |
| 4 | Kavach Family — Android receiver |
| 5 | Kavach Desktop — Windows receiver |
| 6 | Hardening — foreground service, battery exemption, boot restart |
