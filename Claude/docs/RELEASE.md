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

**One version for every app.** `Claude/VERSION` (now **1.10.1**) is the only
version. Kavach Kid, Kavach Family and Kavach Desktop all build with it: Gradle
reads it for `versionName` / `versionCode` (x×1,000,000 + y×1,000 + z), and
`npm run sync-version` (run by every Desktop build) copies it into
`package.json`. Any change to any app bumps `Claude/VERSION`, so every app
ships with the new number even if only one of them changed. The `structure`
job of this workflow fails if the apps drift apart.

**One pipeline.** A change under `Claude/` starts one run of this workflow. Its jobs:
`version`, the checks `structure` and `firestore-rules` (a separate workflow,
`claude-validate`, until 13 Dec 2026), `android`, `windows`, `package` and `release`.
The build and the release do not wait for the two checks; a failed check fails the run.

## What the zip contains

```
Kavach_Claude_<version>.zip
├── Android/
│   ├── KavachKid_<version>.apk       (child phone)
│   └── KavachFamily_<version>.apk    (parent phone)
├── portable/
│   └── KavachDesktop_<version>.exe   (parent PC, runs without installing)
└── windows-x64/
    └── KavachDesktop_<version>.exe   (parent PC, 64-bit installer: Start menu + desktop shortcut, uninstall from Settings → Apps)
```

`windows-x64/` (installer) and `macOS/` are added when those builds exist.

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
| 1 | Kavach Kid, Kavach Family | **Updates** section: "Check for updates daily" (default on) + "Check for updates" / "Update to x.y.z". Downloads the APK (SHA-256 checked) and opens Android's installer. The first time, Android asks to allow "Install unknown apps" for the app. The daily check notifies once per new version (Kavach Kid: not in the no-notification sync mode). |
| 2 | Kavach Desktop | Checks at start and every 6 h; a top-right **Update to vx.y.z** button appears only when a newer version exists. Installed app: downloads and runs the new installer. Portable app: downloads the new exe next to the old one and restarts into it. |
| 3 | All apps | Settings › Updates › **Other versions** lists every version that can be installed (GitHub releases API of this repo; only `claude-v*` releases that carry `latest.json`, so 1.19.1 and later) with Upgrade / Downgrade; each version is read from its own release's `latest.json` and SHA-256 checked. Desktop installs the older installer / portable exe over the current one. Android cannot install an older version over a newer one, so a downgrade saves the APK to Downloads (Android 10+), then opens Android's uninstall prompt; the user installs the file from Downloads (Family: sign in again; Kid: pair again — the parent apps merge the old entry). |

### What protects an update

| SrNo. | Check | Where |
|---|---|---|
| 1 | A download is accepted only from this repo's release `claude-v<that version>`, as `<tag>/<file>` and nothing else | `shared/update.js` `assetParts`, `UpdateManifest.assetParts` |
| 2 | The file's SHA-256 must match the feed | `updater.js`, `UpdateClient.kt` |
| 3 | Android only installs an update signed with the same Kavach release key | Android itself |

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
