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

## Preserved historical Firebase scaffold (not part of this release)

The earlier `main` branch introduced a separate Kotlin/Firebase/Electron design, which remains in `android/sender/`, `android/receiver/`, `windows/receiver/`, `firebase/`, `docs/DESIGN.md`, and `docs/DATA_MODEL.md` for reference. **It is not connected to this PR's Java Android/Python Windows/HTTPS relay implementation.** Do not deploy the Firebase rules expecting these APKs/EXE to use Firebase.

The **active**, tested-source build uses `android/app/`, `windows/app.py`, `server/app.py`, and the one `.github/workflows/build-release.yml` pipeline. Read [merge notes](docs/MERGE_NOTES.md) and [archived Firebase security notes](docs/FIREBASE_SECURITY_LEGACY.md) for the distinction. The old `android/sender/app/google-services.json` is a dummy placeholder only; never replace that tracked file with a real credential.
