# Kavach Desktop for macOS

The Mac app is **the same Kavach Desktop as on Windows**: one code, in
[`../windows/receiver`](../windows/receiver). This folder holds only what the Mac
needs on top of it. Since 1.25.0.

| SrNo. | File | What it is |
|---|---|---|
| 1 | `icon.png` | The app icon (1024 × 1024); electron-builder turns it into the Mac icon |
| 2 | `build-dmg.sh` | Signs the built app (ad-hoc) and packs it into the disk image |
| 3 | `ci-check.sh` | Run by the pipeline on a real Mac: checks the disk image, the update swap and that the app opens |

The Mac-only code of the app itself is `windows/receiver/src/mac.js` (menu, menu-bar
icon, open at login, replacing the app) and `windows/receiver/src/shared/mac.js` (the
rules, unit-tested in `test/mac.test.js`).

**Built for:** Apple silicon (arm64). **Delivery:** `macOS/KavachDesktop_<version>.dmg`
inside `Kavach_Claude_<version>.zip`, and as a file of the GitHub Release.

## Install (once)

| SrNo. | Step | What you see |
|---|---|---|
| 1 | Open `KavachDesktop_<version>.dmg` and drag **Kavach Desktop** onto **Applications** | The disk image window with the app, an Applications shortcut and a short note |
| 2 | Open Kavach Desktop from Applications | macOS says it cannot be opened. Choose **Done** |
| 3 | System Settings › Privacy & Security, scroll down, **Open Anyway**, then confirm | Kavach Desktop opens. This is needed once |
| 4 | Sign in; when macOS asks, **Allow** notifications | SMS and call alerts pop up as Mac notifications |

Step 2 and 3 exist because the app is not signed with an Apple Developer ID (see
"Signing" below). Open the app **from Applications**, not from the disk image: a copy
run from the disk image cannot update itself.

## What is different from Windows

| SrNo. | Windows | Mac |
|---|---|---|
| 1 | No menu | A Mac menu: About Kavach Desktop, Settings… (⌘,), Hide, Quit (⌘Q); Edit (⌘C, ⌘V, ⌘A); Window; Help |
| 2 | Tray icon with Open and Quit | The same icon and menu in the menu bar |
| 3 | Start-up › **Start with Windows** | Start-up › **Open Kavach Desktop at login** (starts hidden, in the menu bar) |
| 4 | Start-up › **Close to the tray instead of quitting** | Start-up › **Keep running in the menu bar when the window is closed** (ticked at first) |
| 5 | Settings › Updates: "… · Installer" or "… · Portable" | "… · Mac app" |
| 6 | An update runs the Setup with no wizard | An update swaps the app in its folder (below) |
| 7 | Alerts appear without asking | macOS asks once to allow notifications |

Everything else is the same code and looks the same: sign-in, pairing, SMS, Calls
(filter chips, column widths, Copy table), Location, the Kavach Kid version (red when
it is not the latest), Settings, About Us. A click on the Dock icon opens the window
again after it was closed.

## Updates

The rules are the Windows rules: **Update automatically** (ticked at first) checks
GitHub once a day and installs a newer full release while the window is idle; a beta
is never installed. Unticked: Check for updates, **Update to vx.y.z** and Other
versions work by hand. Other versions lists only releases that have a Mac download
(1.25.0 and later).

How a new version is installed on the Mac:

| SrNo. | Step | Where |
|---|---|---|
| 1 | The disk image is downloaded from this repo's release and its SHA-256 is checked | `updater.js` |
| 2 | A small script is started and Kavach Desktop closes | `mac.js` `swap` |
| 3 | The script copies the new app out of the disk image, next to the old one | `shared/mac.js` `UPDATE_SCRIPT` |
| 4 | The new app's signature must verify; otherwise the old app stays | `codesign --verify --deep --strict` |
| 5 | The old app is moved aside, the new one takes its place, and it is opened again (hidden if the window was hidden) | the same script |

If any step fails, the old app is left or put back and opened again, so alerts keep
coming. The script writes what it did to
`~/Library/Application Support/Kavach Desktop/updates/mac-update.log`. It never asks
for a password and never clears a macOS quarantine flag.

When the app cannot replace itself (it runs from the disk image, or sits in a folder
you cannot change), **Update to vx.y.z** downloads the new disk image and opens it for
you to drag over.

## Open at login

"Open Kavach Desktop at login" writes
`~/Library/LaunchAgents/com.krishna.kavach.desktop.login.plist`, which opens the app
hidden when you log in; unticking the box deletes that file. macOS may show "Background
item added" once. A launch agent is used, and not a login item, because it can start
the app hidden and because login items are unreliable for an app without a Developer ID.

## Signing

Kavach Desktop for the Mac is used on its owner's own Mac and is not handed out, so
it needs no Apple Developer ID.

| SrNo. | Secrets in the repo | What the pipeline does | First open |
|---|---|---|---|
| 1 | None of the five below (today) | `build-dmg.sh` signs ad-hoc | Open Anyway, once |
| 2 | All five | electron-builder signs with the Developer ID and notarises | A normal double-click |

The five optional secrets (the same names as in the Evict repo): `MACOS_CERT_P12_BASE64`,
`MACOS_CERT_PASSWORD`, `APPLE_ID`, `APPLE_TEAM_ID`, `APPLE_APP_PASSWORD`. Row 2 has
never run, because the secrets do not exist; the same checks (`ci-check.sh`) run after
it, so a build that does not open cannot be released.

## Build on a Mac

```bash
cd windows/receiver
npm ci
npm test
CSC_IDENTITY_AUTO_DISCOVERY=false npm run dist:mac
bash ../../macOS/build-dmg.sh "dist/mac-arm64/Kavach Desktop.app" "dist/KavachDesktop_$(node -p "require('./package.json').version").dmg"
bash ../../macOS/ci-check.sh "dist/KavachDesktop_$(node -p "require('./package.json').version").dmg" "$(node -p "require('./package.json').version")"
```

## Checks only your Mac can make

The pipeline proves the disk image, the swap and that the app opens. It cannot sign in,
pair a phone or look at the screen. The list is in
[`../docs/RELEASE.md`](../docs/RELEASE.md), "Device checklist for 1.25.0".
