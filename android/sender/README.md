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

## Updates (1.10.0, automatic since 1.24.0)

Settings has an **Updates** section with a tick box **Update automatically**, ticked from the
first start. Ticked: Kavach Kid checks this repo's release feed once a day and installs a newer
full release in the background, with no screen (Android 12 or later, and "Install unknown apps"
allowed once for Kavach Kid - Permissions check has a row **Install updates** for it). A beta is
never installed. Where Android will not install silently, Settings shows "x.y.z is ready" and
**Update to x.y.z**: one tap finishes it. Unticked: nothing is checked or installed by itself;
"Check for updates" / "Update to x.y.z" and **Other versions** (upgrade or downgrade) work by hand.
The APK always comes from this repo's own GitHub Releases, is SHA-256 checked, and Android
refuses one signed with another key. Details and the device checklist: `docs/RELEASE.md`.

## The exact version, for the parent (1.24.0)

Kavach Kid writes its exact build to its device record with every heartbeat, and at once after
an update: `appVersion`, `appVersionCode`, `appBuild`, `appChannel`, `appBuiltOn`, `appUpdatedAt`
(`docs/DATA_MODEL.md`). Kavach Desktop and Kavach Family show it as
"Kavach Kid 1.24.0" (a beta with its own name, "Kavach Kid 1.25.0-beta.412"), in red when it is not the latest.

Kavach Kid shows its own version in two places only: the main screen and Settings › Updates. On a
test (pull-request) build both show the full name, "1.24.0-beta.95". About Us shows no version
since 1.24.0; the feedback mail still names the exact build.

