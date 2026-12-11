# Kavach — Design

> **Independent Kotlin/Firebase/Electron design on main.** Kotlin sender/receiver and Electron desktop code now exist; this planning document may describe capabilities beyond those actually implemented (notably push-location behavior). See their platform READMEs and current source for feature status. It is **not interoperable** with the Java/Python/HTTPS release in this PR. See [merge notes](MERGE_NOTES.md) and [HTTPS architecture](ARCHITECTURE.md).

## Purpose

Kavach lets a parent monitor their own minor child's Android phone from the
parent's own phone or a Windows PC. It is a transparent, consented
parental-monitoring tool — the child's app shows plainly that it is active and
what it shares. It is **not** covert surveillance software.

## Apps

| App | Platform | Role | Stack |
|-----|----------|------|-------|
| Kavach Kid | Android | Sender (child) | Kotlin |
| Kavach Family | Android | Receiver (parent) | Kotlin |
| Kavach Desktop | Windows | Receiver (parent) | Electron + Firebase Web SDK |

## Tracked signals

| Signal | Direction | Trigger |
|--------|-----------|---------|
| SMS | child → parent | on receive (push) |
| Calls | child → parent | on call end (push) |
| Battery + charging | child → parent | on plug/unplug + level change (push) |
| Location | parent → child → parent | on parent request (pull) |

## Architecture

The two phones and the PC never talk directly — they all talk to **Firebase**,
so they do not need to be online at the same time.

```
 Kavach Kid (child)        Firebase            Kavach Family / Desktop (parent)
  SMS receiver     ─push─▶  Firestore  ─push/listen─▶  live feed
  Call observer    ─push─▶  (history)                   map + history
  Battery receiver ─push─▶                              battery + charging
  GPS (on wake)    ◀─FCM──  FCM        ◀─command──────  "Locate now"
```

- **Firestore** holds the device record, telemetry and commands.
- **FCM** pushes to the parent phone and wakes the child phone for a locate request.
- **Windows** uses Firestore real-time listeners (`onSnapshot`) and needs no FCM.

## Why location is pull, not push

Continuous GPS drains the battery and is more intrusive than needed. Instead,
the parent taps "Locate now"; a high-priority FCM data message wakes the child
app (even if closed or dozing), it takes one fix, writes it, and goes back to
sleep. This also means the sender needs no always-on foreground service for
location.

## Screens

### Kavach Kid (child)
A status screen: "Active — sharing with <parent>", plus rows showing Location
(on request), Messages (syncing), Calls (syncing), and Battery (live % +
charging). Transparent by design.

### Kavach Family (parent, Android)
Status bar (child name, online, battery + charging) · live map with "Locate
now" · SMS/call count cards · live feed of SMS, calls and plug/unplug events.

### Kavach Desktop (parent, Windows)
Window with a left nav rail (dashboard, map, history, settings) and a main
panel: online + battery status, "Locate now", live map, and the same live feed.

## Distribution

Google Play restricts `READ_SMS` / `READ_CALL_LOG` to default SMS/dialer apps,
so the Android apps are distributed as **sideloaded APKs**, not via Play Store.

## Android constraints to handle (Phase 6)

| Constraint | Handling |
|-----------|----------|
| `READ_SMS` / `READ_CALL_LOG` restricted | Sideload; prominent in-app disclosure |
| Background location | `ACCESS_BACKGROUND_LOCATION` + disclosure; only on FCM wake |
| Doze / battery optimisation | Foreground service for capture; battery-optimisation exemption |
| Android 13+ notifications | Runtime notification permission |
| Restart after reboot | `BOOT_COMPLETED` receiver |

## Build phases

| Phase | Scope |
|-------|-------|
| 1 | Firebase project + security rules + data model *(current)* |
| 2 | Kavach Kid — GPS sender |
| 3 | Kavach Kid — SMS + call + battery capture |
| 4 | Kavach Family — Android receiver |
| 5 | Kavach Desktop — Windows receiver |
| 6 | Hardening — foreground service, battery exemption, boot restart |
