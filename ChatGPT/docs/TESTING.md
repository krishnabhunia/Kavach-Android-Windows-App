# Validation and acceptance

## Automated checks in the unified workflow

Python tests cover Unicode encryption/decryption, nonce variation, tampering and cross-device/event binding, origin validation, pairing expiry/reuse, role isolation, receiver revocation, command cancellation/expiry, idempotent retries, data deletion/retention, request-size limits, no plaintext payload/token persistence, atomic store concurrency and corrupt-store fail-closed behavior.

Updater tests cover semantic ordering, beta exclusion, checksum failures, untrusted URLs/redirects, no token forwarding to asset hosts and extracting only the exact installer ZIP entry. Windows tests exercise all seven pages, battery/charging rendering and DPAPI round trips. Android JVM tests cover the GCM implementation. Android lint and both flavor builds run on the CI runner. Test reports and a Windows offscreen UI smoke image are included in successful bundles.

A passing build is not a physical-device test. No real Android phone, GPS fix, live SMS/call, Windows installation or production HTTPS server is available to the authoring session. The following checklist must be executed by the device owner before relying on the apps.

## Physical-device checklist

| Test | Expected result |
|---|---|
| Fresh sender install | Nothing collected until setup consent, category opt-in and Start |
| Receiver permissions | No call-log, SMS or location permissions requested by receiver |
| Pair Android + Windows separately | Both show the same sender; reused/expired invitation rejected |
| Battery level changes | Both receivers show the reported percentage and capture time |
| Connect/disconnect charger | Charging/full/discharging/not-charging state changes independently of percentage |
| Incoming/outgoing/missed call | New log entry appears after the call provider records it, with available name/number/type/duration |
| New incoming/sent SMS | Allowed provider records appear; heuristic code masking is checked with non-sensitive samples |
| Denied call/SMS permission | Category stays off; battery/location categories are not blocked |
| Request GPS then decline | No coordinates acquired; a declined response is shown |
| Approve GPS | Exactly one fix, capture time and accuracy are shown; no continuing location subscription |
| Approximate location permission | Result is labelled with actual accuracy or reported unavailable, never falsely precise |
| Disable location / no provider / timeout | No stale position passed off as a fresh result |
| Receiver revoked during request | Request is cancelled; revoked receiver gets HTTP 401 on future access |
| Request expires | Sender cannot approve the expired request |
| Stop sharing / block notifications | Collection stops, unsent events are discarded on explicit Stop, in-flight upload caveat is visible |
| Reboot / force-stop | No hidden auto-resume; owner must open and start sharing |
| Network loss and recovery | Encrypted queue retained, retry backoff, no duplicated event IDs within retention |
| Queue full | Explicit sync error, no silent eviction of pending events |
| Local credentials damaged | Fail closed without silently recreating/overwriting secrets |
| Private GitHub update check | Read-only token works; missing token gives a useful error |
| APK upgrade with persistent key | Same package/signing key, higher versionCode, data retained |
| Windows update | Newer-version button only; digest checked; per-user installer starts after confirmation |
| Forged update/digest mismatch | No installer launched |
| Windows fresh profile / actual EXE | Starts, pairs and operates outside the source checkout |

Record device model, Android version, OEM power settings, Windows version and release version with results. Also test across Wi-Fi/mobile networks, dual SIM where relevant, device lock/unlock, Android rotation and long offline periods. Do not use OTPs or another person's messages as test fixtures.

## Warning cleanup (KW1-r1)

Python warnings are treated as errors. Android lint treats warnings as errors, including checked synchronous storage acknowledgements without disabling detectors. The Windows packaging wrapper retains the complete log and fails on unhandled warnings. CI runs the actual packaged EXE with `--smoke-test <report.json>` using offscreen Qt, a temporary encrypted profile and disabled network callbacks; it verifies all seven pages, battery rendering and a real DPAPI round trip. This does not verify live pairing, installation/upgrade or physical Android behavior.

Dependency versions are committed in `poetry.lock` and checked before CI installation. Actions are pinned to verified supported release commits. Android uses API 37 / AGP 9.1.1 / Gradle 9.3.1 with Java 17; minSdk remains 30. The Firebase/Kotlin scaffold remains reference-only.

Qt Essentials 6.12.1 supplies the receiver's Core/Gui/Widgets modules without the older upstream cached Python 3.10 bytecode. The publish job downloads the raw digest-verified artifact and validates its source/version, four binary hashes, safe paths and CRC with Python before naming it as the single release ZIP; workflow permissions are unchanged.
