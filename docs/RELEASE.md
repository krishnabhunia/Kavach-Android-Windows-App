> **Historical Firebase release instructions (not the active workflow after this conflict resolution).** The original `.github/workflows/kavach-release.yml` is preserved at [`docs/archived-ci/kavach-release.yml`](archived-ci/kavach-release.yml). The approved Java/Python/HTTPS release now uses [`.github/workflows/build-release.yml`](../.github/workflows/build-release.yml) and [`SETUP.md`](SETUP.md). Both codebases remain, but only the HTTPS app set is packaged by this PR's unified workflow. The root `VERSION` from `main` is `1.5.1`; historical examples below are not current artifacts.

# Kavach — build and release

Workflow: `.github/workflows/kavach-release.yml` (**Kavach - build and release**).

| SrNo. | Trigger | Result |
|---|---|---|
| 1 | Pull request | Beta build, artifact `Kavach_<VERSION>-beta.<run>` |
| 2 | Push / merge to `main` | Artifact `Kavach_<VERSION>` and GitHub Release `v<VERSION>` (only when releasable) |
| 3 | Manual (Actions → Run workflow) | Beta build |

The release version lives in the root `VERSION` file (now **1.5.0**). Each app keeps
its own version (`versionName` in Gradle, `version` in `package.json`).

## What the zip contains

```
Kavach_1.5.0.zip
├── Android/
│   ├── KavachKid_<version>.apk       (child phone)
│   └── KavachFamily_<version>.apk    (parent phone)
└── portable/
    └── KavachDesktop_<version>.exe   (parent PC, no installer)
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
