# Approved scope and repository standards mapping

| Requirement | Implementation / boundary |
|---|---|
| Android sender + Android receiver + Windows receiver | Two native Android flavors; Python/PySide6 Windows receiver |
| Caller details and SMS | New Android provider events after opt-in and permitted access; not guaranteed live ringing, historical import or delayed old-row updates |
| Battery percentage and charging status | Independent controls, distinct values, timestamps and activity records on receivers |
| GPS only when requested | Receiver request → sender approval → one fix → encrypted result; no continuous/background location |
| Approved visual direction | Navy navigation/headers, light cards, blue actions, battery emphasis and separate activity/device/settings views |
| `docs`, `windows`, `macOS`, `android` | Present; `macOS` explicitly reserved and skipped |
| Shared `common` source/scripts | Present; relay has a separate `server` folder |
| ChatGPT PR starts `cgpt-` | PR uses this prefix; no auto-merge is enabled |
| Version `x.y.z`, automatic management | Stable SemVer from release tags/conventional commits; prerelease suffix only for beta builds |
| PR beta, main stable | Unified workflow prereleases PR builds; main stable publication requires signing secrets |
| One workflow, one artifact ZIP | One ChatGPT-scoped workflow builds both Android apps and Windows outputs; one final artifact, no per-platform artifacts. Claude is independently maintained under `Claude/` with its own workflows. |
| Internal distribution layout | `portable/`, `windows-x64/`, `Android/`; no fake macOS binary; Sender and Receiver get distinct APK filenames |
| Version visible in application | Windows main sidebar and Android Settings/onboarding |
| Desktop update button only when newer release exists | Top-right Windows `Update to vx.y.z` button hidden otherwise |
| Startup / manual update check | Implemented in all clients; private repo requires optional read-only GitHub token |
| Windows background download / silent install | User-initiated verified download and per-user silent installer after app exits |
| Android daily check and optional beta | OS-scheduled daily metadata job and Settings switches; Android may delay jobs |
| Silent Android installation | Deliberately not implemented: user must confirm Android installation; no OS bypass |
| Reproducible update signatures | Persistent Android keystore required for stable builds; disposable previews are clearly separate |
| Python preference | Windows and relay tooling target Python 3.12; CI uses 3.12.4 and Poetry |
| SQL preference | No SQL required in initial small relay; future relational adapter designated Microsoft SQL Server |

## Not delivered by a source-code PR

Live hosting/DNS, real device credentials, a production keystore, a Windows publisher certificate, store submission/approval, physical-device acceptance and an independent security audit are operator/release-owner tasks. The UI design approval is not a claim that those operational tasks have been completed.
