# Security, privacy and deployment boundaries

This implementation is for the user's own devices or devices whose owners explicitly understand and approve the sharing. It is not a covert monitoring product. Setup requires consent, categories default off, the sender displays sharing status and a persistent Stop notification, and location needs approval for each request. There is no hiding of the icon, permission bypass, call recording, accessibility scraping, remote control or background GPS collection.

## Protection implemented

- HTTPS-only app origins; authenticated API redirects are rejected. Device-scoped random credentials are hashed at rest on the relay. Administrator credentials are provisioning-only.
- AES-256-GCM event encryption with fresh random nonces and authenticated device/event identifiers. The server does not receive encryption keys or plaintext SMS/call/location/battery payloads.
- Single-use 10-minute invitations, receiver role checks, sender-controlled revocation, deletion endpoints, bounded data and expiring requests.
- Android Keystore-backed encrypted preferences and disabled backup; Windows current-user DPAPI for credentials and cached data. Neither client falls back to plaintext if secure storage fails.
- APK signing keys and server secrets are excluded from version control and distribution packages. No shared hard-coded backend or credentials.
- Update origin restrictions, exact ZIP-member extraction, download size cap and verification against GitHub's API-provided SHA-256 before Windows installer execution.

## Important limitations

Encryption does not hide routing metadata, device names, timing or IP addresses from the server/operator. All receivers for one sender share a group encryption key. Revocation blocks future relay access but cannot recall already downloaded data, copied keys, invitation screenshots or backups. Compromised devices or a compromised release-signing/GitHub account are outside this protection boundary. There is no independent security audit, forward secrecy, certificate pinning, hardware-attested identity or Windows Authenticode release signing in this initial implementation.

Security-code masking looks for a small set of English/Hindi keywords and 4–8 digit numbers. It is best effort, not a guarantee: other codes, languages and sensitive financial/medical/personal content can still be shared. Disable SMS entirely where that is unacceptable. Do not enable collection for another person's private messages without their explicit agreement.

Android and distribution policies may prevent SMS or call-log access. The app explains denial and leaves that category off; it does not change the default dialer/SMS role, request root, use accessibility or circumvent the installer. This is a personal-distribution beta, not a claim of Google Play approval. Review store eligibility and all applicable privacy obligations before distributing it more widely.

An Android force-stop, reboot, permission change, notification block, OEM power policy or network outage can stop/delay sharing. No real-time delivery guarantee is made. GPS accuracy depends on hardware, providers and the permission actually granted. An offline outbox can deliver an older event later; use the event's captured/occurred time, not just receipt time.

This beta uses provider ID cursors. Delayed changes to an old SMS row (for example a queued message becoming sent after newer IDs have been processed) can be missed. No historical import, MMS/RCS, live caller-ID service, arbitrary app notifications or call audio is included.

Production operators must add suitable ingress abuse protection, backups, availability monitoring, retention cleanup for inactive senders, dependency scanning, deployment change control and key rotation procedures. Do not run the relay directly on public unencrypted HTTP. Keep the administrator endpoint/network access limited to trusted operators where practical.

## Primary platform references

- https://developer.android.com/guide/topics/permissions/default-handlers
- https://support.google.com/googleplay/android-developer/answer/10208820
- https://developer.android.com/develop/background-work/services/fgs/service-types
- https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- https://developer.android.com/training/monitoring-device-state/battery-monitoring
- https://developer.android.com/studio/publish/app-signing
- https://docs.github.com/en/rest/releases/assets

These references explain platform constraints; they do not certify this application's security or store eligibility.

## Historical Firebase implementation notes

The Kotlin/Firebase/Electron implementation on `main` has its **own active application code and Firestore security rules** in `firebase/firestore.rules`, with older design assumptions documented in [FIREBASE_SECURITY_LEGACY.md](FIREBASE_SECURITY_LEGACY.md). These rules and Firebase credentials do **not** secure or authenticate the HTTPS relay implementation covered by this document; do not interchange devices, invitations, or credentials between the two systems.
