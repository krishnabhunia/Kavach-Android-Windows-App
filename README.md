# Kavach — Android + Windows

Consent-based sharing from **Android Sender** to **Android Receiver** and **Windows Receiver**. Native Android apps and a Python/PySide6 desktop app implement the approved navy/blue/light-card design, including battery percentage and charging state.

**Initial beta implementation.** This repository does not include a deployed backend, real device credentials, production signing keys, or a claim of physical-device acceptance. Read [setup](docs/SETUP.md) before use.

| Component | Included |
|---|---|
| Android Sender | Explicit setup consent; per-category controls; visible, stoppable sharing; new call-log/SMS events where Android grants access; battery %, charging/full/not-charging states; approval for each location request; receiver invitations and revocation |
| Android Receiver | Dashboard, battery/charging cards, activity filters, location request/approval status, last reported coordinates and map hand-off, encrypted cache, update settings |
| Windows Receiver | Dashboard; Calls/SMS search; Battery, Location, Devices and Settings pages; foreground polling; DPAPI-protected configuration/cache; verified-download update installer |
| HTTPS relay | Role-scoped credentials, one-use invitations, revocation, bounded encrypted event storage, replay/idempotency checks and expiring location requests |
| Build/release | One workflow, two APKs, Windows portable EXE and per-user installer, one downloadable ZIP, automatic SemVer and beta/stable releases |

## Repository layout

```
android/       Native Java Android app with sender / receiver product flavors
windows/       Python 3.12.4 + PySide6 receiver and Inno Setup installer
macOS/         Reserved; no macOS application is included or built
common/        Wire protocol, release updater and build/provisioning scripts
server/        Ciphertext-only FastAPI relay and HTTPS deployment configuration
docs/          Setup, architecture, security, acceptance tests and standards mapping
tests/         Relay, cryptography, updater and Windows UI/DPAPI tests
```

## Start here

1. Deploy the HTTPS relay and create one private sender setup file using [docs/SETUP.md](docs/SETUP.md).
2. Install the sender APK, import its setup, enable only the desired categories, and start visible sharing.
3. Create a separate one-use receiver invitation for the Android receiver and Windows receiver.
4. Run the physical-device checklist in [docs/TESTING.md](docs/TESTING.md) before relying on the apps.

No SQL database is required: the small single-host relay stores ciphertext in a locked, atomically replaced JSON file. Multi-host/high-volume operation needs a separate storage implementation; Microsoft SQL Server is the intended relational option, not SQLite.

## Important limits

Call-log and SMS access can be restricted by Android, the installer, or distribution policy. This beta does not impersonate a default dialer/SMS app and does not bypass permission restrictions. Call details come from the call log after the provider records the call, not a guaranteed live ringing alert. SMS capture covers new inbox/sent provider records after consent; it is not an MMS/RCS/WhatsApp reader.

GPS is a one-time, locally approved request, not hidden or continuous tracking. Sharing resumes only when the owner starts it; Android/OEM power management can interrupt or delay sync. Polling is near-real-time, not a delivery-time guarantee.

Production Android releases require a persistent signing key configured in GitHub Secrets. Unsigned/unconfigured production releases fail closed. PR builds without these secrets use isolated `.preview` package IDs with disposable debug signatures; they are not production upgrades.

See [architecture](docs/ARCHITECTURE.md), [security](docs/SECURITY.md), and [repository standards](docs/REQUIREMENTS.md).

## Two independent implementations in this repository

The current `main` branch also contains an actively developed **Kotlin/Firebase/Electron** implementation, not merely a scaffold. Both codebases remain in this repository, but **they cannot communicate with each other**: pairing identities, events, authentication, update mechanisms and release signing differ.

| Implementation | Android sender | Android receiver | Windows receiver | Backend |
|---|---|---|---|---|
| **This PR: HTTPS / Java–Python** | `android/app/` sender flavor | `android/app/` receiver flavor | `windows/app.py` (PySide6) | `server/app.py` (FastAPI encrypted relay) |
| **Firebase / Kotlin–Electron** | `android/sender/` | `android/receiver/` | `windows/receiver/` (Electron) | `firebase/` (Firestore + Auth) |

`main`'s Kotlin sender, Kotlin receiver and Electron Windows app have source code and their own tests. The Firebase receiver's implemented SMS slice and Windows desktop feature set are described in their respective READMEs. They are preserved and checked by the unified CI workflow, **but they are not packaged in the Java/Python/HTTPS beta ZIP**. Firebase secrets/configuration must never be supplied to the HTTPS client apps.

The root [`VERSION`](VERSION) retains the newer `main` baseline (`1.5.1`) to prevent a version rollback. The HTTPS beta version is computed by [`common/scripts/version.py`](common/scripts/version.py) from Git history and stable tags. The two implementations are **not** assumed to share a version, signing identity or release channel.

[Merge decisions](docs/MERGE_NOTES.md) · [Firebase implementation notes](docs/DESIGN.md) · [Current HTTPS security](docs/SECURITY.md) · [Original Firebase security design](docs/FIREBASE_SECURITY_LEGACY.md)
