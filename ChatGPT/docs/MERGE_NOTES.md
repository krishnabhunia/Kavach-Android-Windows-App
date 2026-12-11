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

## Follow-up merge — 10 December 2026

The base advanced to `97d8c1549ae37b7a64491b8590921dc33fb11d14` after PR #7 fixed the legacy Firebase pairing rules and location-command completion. This follow-up merges that actual `main` tip into the existing `cgpt-kavach-sender-receivers` branch.

- Resolve the only textual conflict, `docs/SECURITY.md`, by retaining the active HTTPS security model and linking the updated historical Firebase notes.
- Preserve `firebase/firestore.rules`, `FirebaseRepo.kt` and `KavachMessagingService.kt` exactly as on main: device self-read, first-time owner binding, exact-code pairing lookup without listing, and command completion only after a successful location write.
- Update `docs/FIREBASE_SECURITY_LEGACY.md` with those base fixes. Do not mix Firebase identities or rules into the active encrypted relay implementation.
- Keep the unified workflow and active Android/Windows release targets. No app version is hard-coded for this merge; CI calculates the next beta automatically.
- Track the conflict-maintenance request in [Q1 / issue #8](https://github.com/krishnabhunia/Kavach-Android-Windows-App/issues/8) and `ROADMAP-GHPR.md`. Current-head test/build/review results belong in the PR; historical CI is not evidence for this follow-up.
- Existing owner setup and physical-device acceptance requirements remain open. Keep the PR draft while they are incomplete; never merge or enable auto-merge.

## Conflict resolution — 11 December 2026 (main through d439a437)

`main` advanced another 26 commits since `97d8c154`, including **working** Kotlin Firebase sender/receiver, Electron Windows receiver, build workflows and version `1.5.1`. These are not simply documentation scaffolds. This conflict resolution deliberately retains every new application source file and Firebase rule from `main`, alongside all existing Java/Python/HTTPS source from this PR.

The changed-on-both paths are `.github/workflows/android-sender.yml`, `.github/workflows/validate.yml`, `.gitignore`, `android/receiver/README.md`, `windows/receiver/README.md`, and `VERSION`.

- **Version:** use `main`'s `VERSION=1.5.1` instead of rolling back to `1.0.0`; automatic beta naming remains in the approved `common/scripts/version.py`.
- **Two distinct product stacks:** retain both; clarify build paths and compatibility in `README.md` and platform README files. The current HTTPS release still builds Java Android sender/receiver and PySide6 Windows receiver, not the Firebase apps.
- **One active workflow:** keep `.github/workflows/build-release.yml` to satisfy the project-wide workflow and single ZIP requirement. Preserve the five previous Firebase workflows in `docs/archived-ci/`, including their original release design, as historical artifacts. Add Kotlin sender/receiver Gradle and Electron renderer/unit-test checks as separate **jobs inside that one workflow**, and gate beta/stable publishing on their success.
- **No product migration:** the Firebase sender/receivers have their own working code but no protocol interoperability with the HTTPS relay. No automatic data migration, merged credentials, or change to sender consent behavior is attempted.
- **Documentation:** retain `main`'s recently updated Kotlin/Electron READMEs as authoritative for those source directories. The earlier archived security document describes the old Firebase model; review the current `firebase/firestore.rules` before deploying Firebase. `docs/RELEASE.md` describes the previous Firebase release pipeline; the current HTTPS release uses `docs/SETUP.md`.
- **Safety:** keep both apps' explicit sharing/notification behavior; do not bypass Android permissions. User-facing stable releases still require owner configuration and device testing.

Check the merge commit's PR workflow on the resulting exact head SHA. CI cannot validate physical sender/receiver interoperability, production secrets, or a deployed relay. Keep the PR as **draft**; no auto-merge or push to `main`.

## Follow-up conflict resolution — 11 December 2026 (main through 637b289e)

Main PR #29 moved the independently maintained Kotlin/Firebase/Electron implementation into `Claude/` and introduced path-scoped, namespaced releases. Main also contains Claude's subsequent 1.6.1 changes from PR #31. This resolution uses the latest main tree unchanged for Claude code and its workflows, then places the existing ChatGPT Java/Python/HTTPS implementation under `ChatGPT/`. Old root copies of Claude's code are not carried forward. Historical design/merge documents in this directory remain historical.

- The active ChatGPT workflow is `.github/workflows/chatgpt-release.yml`, scoped to `ChatGPT/**` and its own workflow file. All platform builds run from `ChatGPT/`; one ZIP is uploaded. Claude's workflows and release tags are untouched. The single-workflow requirement is interpreted per independent product, consistent with PR #29.
- Existing ChatGPT `v*` release tags, ZIP names, application IDs, signing identity and updater compatibility are retained. No Firebase integration or protocol migration is implied.
- Run both debug JVM unit-test tasks regardless of signing mode, then lint and assemble the selected debug or release variants. Previous run 48730692738 failed because `:app:testSenderReleaseUnitTest` did not exist once repository signing secrets were present. Verify both resulting APK signatures before packaging. Signing secrets are only injected into the steps that need them.
- Current-head CI and real-device acceptance remain required. Do not merge or enable auto-merge.
