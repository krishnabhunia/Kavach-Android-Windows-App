# Setup and release ownership

When working from a repository checkout, first change into `ChatGPT/`. The separate `Claude/` Firebase implementation is not a backend for this app; this app requires its own HTTPS relay. Do not copy Firebase secrets into these Android projects. The GitHub signing secrets are shared repository inputs, but the package IDs remain different.

## What the owner must supply

- An always-on server and a DNS hostname with a valid HTTPS certificate; both phones and Windows must reach it. A server in India can be chosen for the owner's deployment. No cloud account or paid service is created by this PR.
- One sender Android device (Android 11/API 30 or newer), an Android receiver, and Windows x64 for real-device testing.
- A persistent Android release keystore, its passwords and alias in GitHub Actions secrets. Never paste these into issues, PR comments or chat.
- For private-repository update checks, an optional fine-grained GitHub token restricted to **read-only Contents** on this repository. Save it separately in each app's Settings. It is not used for device sync.

The repository contains implementation and deployment configuration, not live hosting or installed apps.

## Python / Poetry development

CI uses Python **3.12.4**. Install that interpreter and Poetry 2.1.3. In PyCharm Community, open the repository and select the Poetry environment interpreter.

```powershell
py -3.12 -m pip install poetry==2.1.3
poetry env use 3.12
poetry install --with desktop,dev
poetry run pytest
poetry run python -m windows.app
```

Direct dependencies are pinned. The first build resolves transitive dependencies and includes the resulting `poetry.lock` in the ZIP. Once the generated lock is reviewed and committed, subsequent builds install from that lock. The container tracks patched Python 3.12 releases rather than freezing the production server to the old 3.12.4 patch.

## HTTPS relay deployment

The supplied Compose deployment is for a single Linux host. DNS A/AAAA records must point to that server. Allow inbound TCP 80/443. The relay's port 8000 is **not** published publicly.

Copy `.env.example` to `.env`. Set `KAVACH_DOMAIN` to the hostname and replace the administrator value with a random secret, for example generated with:

```sh
python -c 'import secrets; print(secrets.token_urlsafe(48))'
docker compose up -d --build
```

Keep `.env` owner-readable only. Caddy terminates HTTPS; the relay stores state in the named `relay_state` volume. Back up the volume securely. Do not log Authorization headers, request bodies or invitation codes. The admin token is only for provisioning new senders; it is never installed in the apps. Set network-level rate limits and monitoring at your ingress before exposing a production deployment.

The relay is a small single-host implementation, not a horizontally scalable service. It retains at most 2,000 encrypted events per sender; expired entries are pruned on authenticated device access after seven days. An inactive sender's expired ciphertext is not automatically purged until it is accessed or deleted by its owner. Devices, hashes of credentials and receiver labels remain until deletion.

## Create a sender configuration

Run from a trusted workstation or the server checkout with the Python dependencies installed. Set `KAVACH_ADMIN_TOKEN` in the process environment, then:

```sh
poetry run python -m common.scripts.provision --server https://YOUR-HOSTNAME --name "My phone" --output sender-setup.json
```

The file contains the sender's role-scoped credential and a new 256-bit group encryption key. Transfer it privately, import it in **Kavach Sender**, then remove the transfer copy from shared locations. Keep an encrypted backup only if recovery is required. Never commit setup or invitation JSON.

## Pair Android and Windows receivers

On the sender open **Devices → Pair a receiver**. Name the receiver, generate an invitation and transfer it privately. Paste it in the receiver's Devices/setup screen and confirm owner approval. The invite is single-use and expires after 10 minutes. Create another invitation for the second receiver; do not reuse the first.

Select sharing categories on the sender, grant the requested Android permissions, then press **Start visible sharing**. Android notification permission must remain enabled. The persistent notification has a Stop action. Restart the sharing session manually after a reboot/force-stop; no hidden auto-start is implemented.

For location, press **Request location** on a receiver. Open the notification on the sender, approve once, grant while-in-use location permission and keep the screen open while the fix is obtained. Approximate permission yields approximate coordinates where a compatible provider is available. Requests expire in three minutes; acquisition times out after 45 seconds. Opening Maps deliberately hands coordinates to the chosen map provider.

## Production Android signing

Generate a keystore **locally** once (example command; choose your own alias and passwords):

```sh
keytool -genkeypair -v -keystore kavach-release.jks -alias kavach -keyalg RSA -keysize 3072 -validity 10000
```

Back it up offline. Under repository Settings → Secrets and variables → Actions add:

| Secret | Value |
|---|---|
| `KAVACH_KEYSTORE_BASE64` | Base64 bytes of the keystore |
| `KAVACH_KEYSTORE_PASSWORD` | Keystore password |
| `KAVACH_KEY_ALIAS` | Alias chosen above |
| `KAVACH_KEY_PASSWORD` | Key password |

PowerShell can produce the Base64 locally: `[Convert]::ToBase64String([IO.File]::ReadAllBytes('kavach-release.jks'))`. Do not put the output in a repository file. The workflow deletes the temporary keystore after building. Preserve this key for every beta/stable upgrade; replacing it breaks in-place Android updates. Stable application IDs are `com.krishnabhunia.kavach.sender` and `.receiver`.

Without signing secrets, PRs build disposable `.preview` applications. Debug certificates can change between workflow runs. Uninstall old preview apps before installing a preview signed with a different debug key; this removes their local data. Production packages are separate and do not overwrite previews.

## Build and distribution

One GitHub Actions workflow builds/tests both Android apps and the Windows receiver, then uploads one artifact named `Kavach_<version>`; GitHub supplies `.zip` on download. Release assets are explicitly `Kavach_<version>.zip`. The contents are:

```
portable/Kavach_<version>.exe
windows-x64/Kavach_<version>.exe
Android/KavachSender_<version>.apk
Android/KavachReceiver_<version>.apk
docs/
test-reports/
release-manifest.json
SHA256SUMS.txt
poetry.lock
START-HERE.txt
```

The portable EXE is one-file, but it still stores its DPAPI-protected profile in `%LOCALAPPDATA%\Kavach`; it is not a roaming profile on a USB drive. The installer is per-user and does not require administrator rights. Windows binaries are not Authenticode-signed by this initial workflow; Windows reputation/SmartScreen warnings may appear. A publisher certificate and signing integration are a production distribution follow-up.

PR builds publish `x.y.z-beta.<run>.<attempt>` prereleases. Main publishes `x.y.z` stable releases only after signing is configured. SemVer uses `feat:` for minor, breaking-change conventions for major, and other changes for patch. Existing release assets are never overwritten.

Windows checks on startup and from Settings. A top-right Update button appears only for a newer eligible release. Clicking it downloads and verifies GitHub's asset SHA-256, extracts only the known installer entry, closes Kavach and starts the per-user installer with `/VERYSILENT`. Automatic installation is blocked if GitHub does not supply a digest. Relaunch after completion. This is not a publisher-signature substitute.

Android checks on startup, manually and via an optional daily OS-scheduled job; execution may be delayed by Android. It opens the release for downloading the correct APK from the ZIP. Installation still requires the owner's confirmation; no silent-install or permission bypass is attempted.
