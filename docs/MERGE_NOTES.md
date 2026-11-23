# Merge conflict resolution: main → cgpt-kavach-sender-receivers

## Why the conflicts occurred

`main` contains an earlier Kotlin/Firebase/Firestore/Electron scaffold merged from `cld-repo-scaffold-foundation`. This pull request has a separate Java Android Sender/Receiver, Python/PySide6 Windows Receiver and encrypted HTTPS relay implementation. These two designs have incompatible protocols and credential models; they must not be silently mixed.

## Resolutions

- **Current app:** keep the approved and CI-tested Java/Python/HTTPS implementation on this PR. `README.md`, `docs/SECURITY.md` and `docs/ARCHITECTURE.md` describe the current app.
- **Earlier work preserved:** the Kotlin `android/sender/` code, `android/receiver/` and `windows/receiver/` design scaffolds, `firebase/`, `docs/DESIGN.md` and `docs/DATA_MODEL.md` remain as reference material. They are not part of the current APK/EXE and have not been integrated with the HTTPS relay.
- **Security conflict:** keep the active `docs/SECURITY.md` from the current PR; archive the older security text as `docs/FIREBASE_SECURITY_LEGACY.md`.
- **One workflow:** retire `.github/workflows/validate.yml` and `.github/workflows/android-sender.yml`, keep `build-release.yml`. The old validation workflow's static structure/JSON/rules-header checks are retained in `tests/test_legacy_scaffold.py`. The legacy Kotlin sender is not a supported build target of the current release.
- **Ignore rules:** merge existing Android, Firebase, Node, Python, IDE and local-credential exclusions. The pre-existing `google-services.json` in the legacy Android scaffold is an explicitly fake placeholder; never commit actual configuration to that tracked file.
- **Privacy:** the implemented sender still needs explicit sharing opt-in, a visible Stop action, and sender approval for every one-time location response.

## Verification and ownership

Run the single workflow and review the merge commit before merging this PR. A green CI result validates automated checks and builds only. The owner must still set up the HTTPS relay, persistent Android signing, and real Android/Windows device acceptance tests as described in [SETUP.md](SETUP.md) and [TESTING.md](TESTING.md). Leave the PR draft and do not auto-merge.
