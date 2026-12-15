# Kavach Kid — Android Sender (child's phone)

Captures SMS, call log, battery/charging and (on request) location, and
uploads them to Firestore. Transparent status UI.

**Stack:** Kotlin · Firebase (Firestore, Auth, Messaging)

**Package:** `com.krishna.kavach.kid`

## Planned components

| Module | Role |
|--------|------|
| SMS `BroadcastReceiver` | Catch incoming SMS → Firestore |
| CallLog observer | Read a finished call → Firestore |
| Battery `BroadcastReceiver` | Plug/unplug + level change → device doc |
| FCM service | Wake on locate request → one GPS fix → Firestore |
| Pairing | Enter parent's code → bind device |

Code lands in Phases 2–3. See [`../../docs/DESIGN.md`](../../docs/DESIGN.md).

## Discreet mode (1.13.0)

Kavach Kid ships as a plain system-looking utility so a child or a stranger is unlikely to spot it:
- App name **Device Services**, neutral grey gear icon.
- A plain "Service running" home screen - no mention of monitoring, a parent, SMS, calls or location.
- Default sync mode is **No-notification** (periodic): nothing permanent shows. Real-time mode is opt-in and shows a silent, unbranded "Device Services" notification.
- Settings (pairing, permissions, sync mode, updates, About Us) open by **long-pressing** the home screen (hidden entry).

What still reveals it: Android always lists the app's permissions under Settings -> Apps, and the app appears in the full app list; that can't be hidden. This is for a parent monitoring their own minor child's phone.

## Settings

The ⚙ Settings (reached by long-pressing the home screen) opens
Settings: **Permissions check** (SMS, call log, location "Allow all the time", battery
unrestricted, notifications — each with a Fix button), **Sync mode**, **Pairing** (enter the
parent's code; unpairing is done from the parent app), **Updates** (incl. other versions) and
**About Us**. Kavach Kid answers the parent's Locate requests itself (Real-time service within
seconds; otherwise the 15-minute job or opening the app). When the parent removes the phone,
Kavach Kid stops uploading and shows "Not paired".

## Updates (1.10.0)

Settings has an **Updates** section: "Check for updates daily" (on by default) and a
"Check for updates" / "Update to x.y.z" button. The APK comes from this repo's own GitHub
Releases (since 1.19.1), is SHA-256 checked, and is installed through Android's installer (allow "Install unknown
apps" for Kavach Kid the first time). In the no-notification sync mode the daily check stays silent.
