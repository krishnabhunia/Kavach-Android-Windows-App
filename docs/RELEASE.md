# Kavach — build and release

Workflow: `.github/workflows/claude-release.yml` (**Claude Kavach - build and release**).

Everything Claude maintains lives under the top-level `Claude/` folder. A parallel
folder (e.g. `ChatGPT/`) is maintained separately with its own workflow, so the two
never clash. This workflow is scoped to `Claude/**` and uses namespaced tags.

| SrNo. | Trigger | Result |
|---|---|---|
| 1 | Pull request touching `Claude/**` | Beta build, artifact `Kavach_Claude_<VERSION>-beta.<run>` |
| 2 | Push / merge to `main` | Artifact `Kavach_Claude_<VERSION>` and GitHub Release `claude-v<VERSION>` (only when releasable) |
| 3 | Manual (Actions → Run workflow) | Beta build |

**One version for every app.** `VERSION` is the only version. Kavach Kid, Kavach
Family and Kavach Desktop (Windows and macOS) all build with it: Gradle
reads it for `versionName` / `versionCode` (x×1,000,000 + y×1,000 + z), and
`npm run sync-version` (run by every Desktop build) copies it into
`package.json`. Any change to any app bumps `Claude/VERSION`, so every app
ships with the new number even if only one of them changed. The `structure`
job of this workflow fails if the apps drift apart.

**One pipeline.** A change under `Claude/` starts one run of this workflow. Its jobs:
`version`, the checks `structure` and `firestore-rules` (a separate workflow,
`claude-validate`, until 13 Dec 2026), `android`, `windows`, `macos` (since 1.25.0), `package` and `release`.
The build and the release do not wait for the two checks; a failed check fails the run.

## What the zip contains

```
Kavach_Claude_<version>.zip
├── Android/
│   ├── KavachKid_<version>.apk       (child phone)
│   └── KavachFamily_<version>.apk    (parent phone)
├── portable/
│   └── KavachDesktop_<version>.exe   (parent PC, runs without installing)
├── windows-x64/
│   └── KavachDesktop_<version>.exe   (parent PC, 64-bit installer: Start menu + desktop shortcut, uninstall from Settings → Apps)
└── macOS/
    └── KavachDesktop_<version>.dmg   (parent Mac, Apple silicon; since 1.25.0)
```

## Secrets (one-time)

GitHub → repo → **Settings → Secrets and variables → Actions → New repository secret**.

| SrNo. | Secret | Value |
|---|---|---|
| 1 | `KAVACH_KEYSTORE_BASE64` | Contents of `kavach-release.jks.base64.txt` |
| 2 | `KAVACH_KEYSTORE_PASSWORD` | Keystore password |
| 3 | `KAVACH_KEY_ALIAS` | `kavach` |
| 4 | `KAVACH_KEY_PASSWORD` | Same as the keystore password |
| 5 | `GOOGLE_SERVICES_JSON` | Whole text of the real `google-services.json` |

`GOOGLE_SERVICES_JSON` must contain **both** Android apps. In the Firebase console:
Project settings → Your apps → **Add app → Android**, package `com.krishna.kavach.family`,
then download `google-services.json` again (it now lists `com.krishna.kavach.kid` and
`com.krishna.kavach.family`) and paste its full text into the secret.

Without the secrets the workflow still builds (debug key, placeholder config) and shows
**Not releasable** in the run summary; no GitHub Release is published.

Optional, macOS only: `MACOS_CERT_P12_BASE64`, `MACOS_CERT_PASSWORD`, `APPLE_ID`,
`APPLE_TEAM_ID`, `APPLE_APP_PASSWORD` (the same names as in the Evict repo). Kavach
Desktop for the Mac needs none of them. Without them the Mac app is ad-hoc signed and
the release is still published; with all five the pipeline signs with the Developer ID
and notarises. See [`../macOS/README.md`](../macOS/README.md), "Signing".

## Release key — keep it safe

`kavach-release.jks` signs every Kavach Android release. Android only installs an update
signed with the same key, so if the key is lost the apps can never be updated in place.
Keep the `.jks` file and its password in a password manager or another safe place,
never in git.

Switching the phones from the Android Studio (debug) build to the release build is a
one-time **uninstall + reinstall**, and Kavach Kid must be paired again afterwards.

## Checks the workflow runs

- Unit tests for every app (Gradle `testDebugUnitTest`, `npm test`).
- `aapt2 dump badging` (package and version) and `apksigner verify --print-certs` on each APK.
- Run summary table: file, signing key (release / debug), Firebase config (real / placeholder).

## In-app updates

The Kavach repo is **public**, so the apps download straight from its own Releases
(since 1.19.1; no second repo and no extra token).

| SrNo. | What | Where |
|---|---|---|
| 1 | Each version's files: `Kavach_Claude_<v>.zip`, `KavachKid_<v>.apk`, `KavachFamily_<v>.apk`, `KavachDesktop_Setup_<v>.exe` (installer), `KavachDesktop_<v>.exe` (portable), `latest.json` | Release `claude-v<v>` |
| 2 | The update feed: a copy of the newest version's `latest.json` | Release `claude-feed` (marked pre-release, not a version; **do not delete it**) |

Feed address, the same in every app:
`https://github.com/krishnabhunia/kavach-android-windows-app/releases/download/claude-feed/latest.json`
(written by `Claude/scripts/make_update_feed.py`, published by `Claude/scripts/publish_release.sh`).
A fixed address is used instead of GitHub's "latest release" because the parallel `v*`
releases in this repo would take that place.

| SrNo. | App | How it updates |
|---|---|---|
| 1 | Kavach Kid, Kavach Family | **Updates** section, since 1.24.0: a tick box **Update automatically** (ticked from the first start). Ticked: one check a day, and a newer full release installs by itself (see "Update automatically" below). Unticked: nothing is checked or installed by itself; "Check for updates" / "Update to x.y.z" download the APK (SHA-256 checked) and open Android's installer. |
| 2 | Kavach Desktop | The same tick box, since 1.24.0. Ticked: one check a day by the main process; the Setup (or the portable exe) is downloaded in the background and installed with no wizard while nobody is using the window. Unticked: "Check for updates" in Settings, then the top-right **Update to vx.y.z** button; installed app: downloads and runs the new installer; portable app: downloads the new exe next to the old one and restarts into it. |
| 3 | All apps | Settings › Updates › **Other versions** lists every version that can be installed (GitHub releases API of this repo; only `claude-v*` releases that carry `latest.json`, so 1.19.1 and later) with Upgrade / Downgrade; each version is read from its own release's `latest.json` and SHA-256 checked. Desktop installs the older installer / portable exe over the current one. Android cannot install an older version over a newer one, so a downgrade saves the APK to Downloads (Android 10+), then opens Android's uninstall prompt; the user installs the file from Downloads (Family: sign in again; Kid: pair again — the parent apps merge the old entry). |

### Update automatically (1.24.0)

One rule in all three apps: **ticked = the app keeps itself on the newest full release; unticked = everything by hand.**

| SrNo. | Point | Kavach Kid | Kavach Family | Kavach Desktop |
|---|---|---|---|---|
| 1 | Check | Once a day (WorkManager) | Once a day (WorkManager) | Once a day (main process, looked at every 5 minutes) |
| 2 | Install | At once, in the background | Only while Family is not on screen (tried again after 30 minutes, then at growing intervals) | When the window is hidden in the tray, minimised, or the PC or the window has not been used for 5 minutes |
| 3 | How | `PackageInstaller` session with `USER_ACTION_NOT_REQUIRED` + permission `UPDATE_PACKAGES_WITHOUT_USER_ACTION` | same | `cmd /c` waits for the app to close, runs `KavachDesktop_Setup_<v>.exe --updated /S`, starts the app again; the portable exe restarts into the new exe |
| 4 | Beta | Never: only the release feed is read, and a version with any suffix is refused (`AutoUpdate.isRelease`) | same | same (`isRelease` in `shared/update.js`) |
| 5 | By hand (Check for updates, Update to x.y.z, Other versions with Upgrade / Downgrade) | Only with the box unticked | same | same |
| 6 | After the update | `MY_PACKAGE_REPLACED` restarts the sync mode and reports the new version at once | - | The app starts again, hidden if it was hidden |

Where a silent install is not possible the app falls back to one tap or one click, and says so in Settings › Updates:

| SrNo. | Case | What the user sees |
|---|---|---|
| 1 | Android 8 to 11 | "x.y.z is ready" + **Update to x.y.z**: Android always asks for a confirmation there |
| 2 | "Install unknown apps" not allowed for the app | The same; Kavach Kid shows **Install updates · Fix** in Permissions check |
| 3 | The phone maker's installer or Play Protect steps in | The same (`STATUS_PENDING_USER_ACTION`); the app never opens a confirmation from the background |
| 4 | Android 17 and later | The same, until `targetSdk` is raised from 34 to 35 (Android demands a newer target on each release) |
| 5 | Kavach Desktop installed for all users (under Program Files) | The top-right **Update to vx.y.z** button, because Windows asks for an administrator |

The release that brings the tick box (1.24.0) is installed by hand one last time, in every app.

Why 1.24.0 and not 1.23.0: the tick box was built for 1.23.0, but release `claude-v1.23.0` was published from the commit before it was merged (another change carried the same number). A version is published once, so the tick box and the exact Kid version are first released in 1.24.0.

#### Device checklist for 1.24.0 (only a real phone and PC can prove these)

(The checklist for the Mac app, 1.25.0, follows after this one.)

| SrNo. | Check | Expected |
|---|---|---|
| 1 | Kid on Android 12+: publish a higher test release, wait a day or tap **Check now** | The new version installs with no screen; Settings › Updates shows "Last update: old → new"; sync keeps running |
| 2 | Kid: is anything shown by Play Protect or the phone maker's installer? | If yes: Settings shows "x.y.z is ready" and **Update to x.y.z**; one tap installs it |
| 3 | Kid on Android 8 to 11 | "x.y.z is ready" and the button, never a silent install |
| 4 | Kid: Permissions check with "Install unknown apps" off | Row **Install updates** with **Fix**; Fix opens Android's page for Kavach Kid |
| 5 | Kid, Family, Desktop: untick the box | "Automatic updates are off"; Check for updates and Other versions appear; nothing installs by itself |
| 6 | Family: tap **Check now** with a newer release published | "found. It installs by itself when Kavach Family is closed"; with the app closed it updates at the next try (the first is 30 minutes later) |
| 7 | Desktop, installed for one user: leave it minimised or in the tray with a newer release published | It closes, installs with no wizard and comes back (hidden if it was in the tray) |
| 8 | Desktop portable | It restarts into the new exe next to the old one |
| 9 | Desktop installed for all users | No silent install; the **Update to vx.y.z** button shows |
| 10 | Desktop and Family, with a paired Kid on the newest release | "Kavach Kid 1.24.0" in the default colour, and the detail line with build, built date and "updated itself on" |
| 11 | A Kid on a pull-request build whose number is above the newest release | "Kavach Kid 1.25.0-beta.N" in the default colour, in Desktop and Family |
| 12 | A Kid older than the newest release (or a beta of a version that is already released) | The same line in red and bold; pointing at it in Desktop names the newest release; the detail line ends "newest release is x.y.z" |
| 13 | Desktop on a pull-request build | Window title "Kavach Desktop 1.24.0-beta.N"; Settings › Updates "Kavach Desktop 1.24.0-beta.N · Beta"; no version beside the name in the main window; none in About Us |
| 14 | Desktop on a full release | Window title "Kavach Desktop 1.24.0"; Settings › Updates "Kavach Desktop 1.24.0 · Release" |
| 15 | Kid on a pull-request build | Main screen "1.24.0-beta.N"; Settings › Updates the same with "· Beta"; no version in About Us, "Released on" still there |
| 16 | Kid, Family, Desktop: About Us › ✉ Send | The mail subject carries the version with its beta name, e.g. "[Kavach Desktop 1.24.0-beta.N] Feedback" |

### Kavach Desktop for macOS (1.25.0)

The Mac app is the Windows app's code, packaged for Apple silicon by the `macos` job.
Everything about it is in [`../macOS/README.md`](../macOS/README.md). In short:

| SrNo. | Point | How |
|---|---|---|
| 1 | Version | The one `VERSION`, as every app. A change to any app releases the new number for Windows, macOS and Android together |
| 2 | File | `macOS/KavachDesktop_<version>.dmg` in the zip; `KavachDesktop_<version>.dmg` in the release; `mac.dmg` in `latest.json` |
| 3 | Signing | Ad-hoc (no Developer ID needed for one's own Mac); the first open needs **Open Anyway** once |
| 4 | Self-update | Same rules as Windows. The app downloads the disk image, closes, swaps itself and opens again |
| 5 | Proved by the pipeline, on a real Mac | The disk image, the signature, Apple silicon, the version, the swap, that the swapped app opens and stays open, and that a broken download changes nothing (`macOS/ci-check.sh`) |

#### Device checklist for 1.25.0 (only the Mac mini can prove these)

| SrNo. | Check | Expected |
|---|---|---|
| 1 | Open the .dmg, drag Kavach Desktop onto Applications, open it from Applications | macOS blocks it once; System Settings › Privacy & Security › **Open Anyway** opens it |
| 2 | Window title | "Kavach Desktop 1.25.0" (on a pull-request build "Kavach Desktop 1.25.0-beta.N") |
| 3 | Sign in with the parent account | The same children as on the Windows PC; SMS, Calls and Location fill in |
| 4 | Menu bar at the top: Kavach Desktop › Settings… and ⌘, | The Settings panel opens; About Kavach Desktop opens it at About Us |
| 5 | ⌘C, ⌘V, ⌘A in a search box; Calls › Copy table, then paste into Numbers or Notes | The shortcuts work; the table pastes with its six columns |
| 6 | Close the window with the red button | The window goes; the shield stays in the menu bar; a new SMS on the child's phone still alerts |
| 7 | Click the shield › Open Kavach Desktop; also click the Dock icon | The window comes back both ways |
| 8 | The first alert | macOS asks to allow notifications; after **Allow**, alerts appear as Mac notifications |
| 9 | Settings › Start-up | "Open Kavach Desktop at login" and "Keep running in the menu bar when the window is closed" |
| 10 | Tick "Open Kavach Desktop at login", log out and in | Kavach Desktop is running with no window, shield in the menu bar. If the window shows, report it: the hidden start is the part that could not be tested |
| 11 | Settings › Updates | "Kavach Desktop 1.25.0 · Release · Mac app"; the tick box is ticked; "Up to date" after the first check |
| 12 | When the next version is released, leave the box ticked and the window closed | Within a day the app is replaced by itself and reopens hidden; "Last update: 1.25.0 → x.y.z"; macOS does not ask for Open Anyway again |
| 13 | Untick the box, Other versions | Only versions from 1.25.0 on are listed; Update or Downgrade swaps the app and reopens it |
| 14 | Children & devices and the toolbar | The Kavach Kid version, red when it is not the latest, as on Windows |
| 15 | About Us › ✉ Send | The mail body says "System: macOS <version> (arm64)" |
| 16 | The Windows PC after its update to 1.25.0 | Nothing changed: no menu, tray icon, "Start with Windows", "… · Installer" |

If row 12 fails, the reason is in `~/Library/Application Support/Kavach Desktop/updates/mac-update.log`.

### What protects an update

| SrNo. | Check | Where |
|---|---|---|
| 1 | A download is accepted only from this repo's release `claude-v<that version>`, as `<tag>/<file>` and nothing else | `shared/update.js` `assetParts`, `UpdateManifest.assetParts` |
| 2 | The file's SHA-256 must match the feed | `updater.js`, `UpdateClient.kt` |
| 3 | Android only installs an update signed with the same Kavach release key | Android itself |
| 4 | The Mac app is replaced only by an app whose signature verifies; on any failure the old app stays and is opened again | `shared/mac.js` `UPDATE_SCRIPT` |

### Release gates (a release the apps cannot see fails the run)

| SrNo. | Gate | When |
|---|---|---|
| 1 | The feed must pass the apps' own update code (`Claude/scripts/check_update_feed.js`); a feed pointing at another repo must be refused | Every PR and before publishing |
| 2 | After publishing, the feed and every file it lists are read **without signing in**, as the apps do | Release job, last step |
| 3 | No app, script or workflow may name the retired `kavach-releases` repo | `npm test` (`update.test.js`) |

If this repo is ever made private, gate 2 fails and in-app updates stop: the apps cannot
download from a private repo.

### One-time step after 1.19.1 (Krishna)

Installs up to 1.19.0 look for updates in `krishnabhunia/kavach-releases`, which was never
created, so they cannot see 1.19.1. Install 1.19.1 by hand once on each device (PC, parent
phone, child phone) from the release page; from then on the apps update themselves.
The secret `KAVACH_RELEASES_TOKEN` is no longer used and can be deleted.
