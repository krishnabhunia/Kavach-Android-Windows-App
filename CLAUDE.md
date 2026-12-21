# CLAUDE.md — Kavach

Standing instructions for Claude Code in this repository. Keep this file short;
details live in `docs/` (linked below).

## 1. What this is

Kavach is a parent–child device-monitoring family of apps on one Firebase backend.
It is **transparent by design**: the child's app plainly shows that it is active and
what it shares.

| SrNo. | App | Path | Role | Stack |
|---|---|---|---|---|
| 1 | Kavach Kid | `android/sender/` | Child's phone (sender) | Kotlin, Gradle, JDK 17 |
| 2 | Kavach Family | `android/receiver/` | Parent's phone (receiver) | Kotlin, Gradle, JDK 17 |
| 3 | Kavach Desktop | `windows/receiver/` | Parent's PC (receiver) | Electron + Firebase Web SDK, esbuild |
| 4 | Shared Android code | `android/common/` (`update/`, `ui/`) | Compiled into both Android apps via `srcDir` | Kotlin |
| 5 | Backend | `firebase/` | Firestore rules, indexes, rules tests | Firestore, Auth, FCM |
| 6 | Release tooling | `scripts/` | Update feed + GitHub Release publishing | Python, Node, Bash |

Design and schema: `docs/DESIGN.md`, `docs/DATA_MODEL.md`, `docs/SECURITY.md`,
release process: `docs/RELEASE.md`.

## 2. Build and test commands

| SrNo. | What | Command (run from the path shown) |
|---|---|---|
| 1 | Android unit tests | `android/sender` or `android/receiver`: `./gradlew testDebugUnitTest` |
| 2 | Android release APK | same folder: `./gradlew assembleRelease` |
| 3 | Desktop unit tests | `windows/receiver`: `npm ci && npm test` |
| 4 | Desktop run locally | `windows/receiver`: `npm start` |
| 5 | Desktop installer + portable exe | `windows/receiver`: `npm run dist` |
| 6 | Firestore rules tests (emulator) | `firebase/test`: `npm ci && npm test` |
| 7 | Update-feed check | `node scripts/check_update_feed.js` |

Run the tests for every app you touch before pushing. CI
(`.github/workflows/claude-release.yml`) runs all of the above.

## 3. Versioning — one version for every app

- `VERSION` at the repo root is the **only** version. Gradle reads it for
  `versionName`/`versionCode`; `npm run sync-version` copies it into
  `windows/receiver/package.json`.
- **Any change to any app bumps `VERSION`** (SemVer: `feat` → minor, `fix` → patch),
  and the Desktop `package.json` version must match. CI's `structure` job fails if they drift.
- Changes only to `CLAUDE.md` or other non-app files do not need a bump.

## 4. Git, branches and pull requests

| SrNo. | Rule |
|---|---|
| 1 | Conventional commits with a scope: `feat(windows): …`, `fix(common): …`, `docs: …`, `ci: …`. Scopes seen in history: `windows`, `desktop`, `common`, `track`, `repo`. |
| 2 | Claude branches: `cld-<scope>-<topic>` (e.g. `cld-windows-calls-filter-resize-copy`), unless the session assigns one. |
| 3 | Open PRs as **draft**; fill in `.github/pull_request_template.md`. Mark Ready only after CI is green. |
| 4 | Feature requests follow the `ghpr` flow: GitHub issue → HTML design options in `docs/designs/` → owner approval → build. Track them in `docs/ROADMAP-GHPR.md`. |
| 5 | User-visible Desktop changes go in `windows/receiver/CHANGELOG.md` under "Next version", with `<!-- closes: #N -->` where relevant. |
| 6 | Never merge or approve PRs yourself; the owner merges. |

## 5. Do not

| SrNo. | Don't | Why |
|---|---|---|
| 1 | Commit real `google-services.json`, `firebase-config.json` secrets, keystores (`*.jks`, `*.keystore`), `.env`, or signing text files | The two tracked `google-services.json` files are dummy placeholders; real ones come from CI secrets |
| 2 | Touch `ChatGPT/**` or `.github/workflows/chatgpt-release.yml` | Maintained separately by another agent; PRs titled `cgpt-…` are theirs |
| 3 | Delete the `claude-feed` release or rename release tags `claude-v<version>` | Every installed app reads its update feed from `claude-feed/latest.json` |
| 4 | Name the retired `kavach-releases` repo anywhere | `update.test.js` fails on it |
| 5 | Add hidden collection, permission bypasses, or silent background location tracking | Kavach must stay transparent to the child |

## 6. Gotchas

- The app moved from `Claude/` to the repo root on 20 Dec 2026. Some docs and comments
  (e.g. `docs/RELEASE.md`, Gradle error text) still say `Claude/VERSION` or `Claude/scripts/…`:
  read them as `VERSION` and `scripts/…`.
- A change to `firebase/firestore.rules` does nothing until it is **published** to the live
  Firebase project (see `firebase/README.md`). Remind the owner in the PR description.
- Without CI secrets the workflow still builds (debug key, placeholder config) but marks
  the run **Not releasable**; that is expected on forks and in local builds.

## 7. Communication style (owner preference)

- Reply in tables with a short reasoning column where possible; avoid long paragraphs.
- Table serial-number column header is `SrNo.`.
- Dates in IST.
