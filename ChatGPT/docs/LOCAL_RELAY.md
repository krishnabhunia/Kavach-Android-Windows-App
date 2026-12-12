# Pair Android to Windows without a cloud VM or purchased domain

This optional mode hosts the existing encrypted HTTPS relay on your Windows PC. The same packaged `Kavach_<version>.exe` runs either Windows Receiver or the separate Relay Host window. No Python, Docker, Poetry, Firebase configuration, Google Cloud VM, or purchased domain is needed on the PC. Tailscale must be installed separately and configured by you on Windows and Android.

**The PC must stay awake and online, Relay Host must remain open and running, and both devices must stay connected to Tailscale. This is not an always-on cloud service.** Keep the original HTTPS deployment in `SETUP.md` when an independently hosted server is required. Changing the hosting address requires a new setup/pairing; no automatic migration between hosts is implemented.

## Cost and ownership

Tailscale's Personal plan currently supports personal, non-commercial use without a subscription fee, subject to its current limits. PC electricity and internet/mobile data still cost money. This feature creates no cloud resources, starts no paid trial, installs no background service and changes no firewall or sleep settings. Google Cloud's free Compute Engine allowance is region-limited; do not assume a Mumbai VM is free.

Official references checked 11 December 2026:
- https://tailscale.com/pricing
- https://tailscale.com/docs/account/manage-plans/free-plans-discounts
- https://tailscale.com/docs/features/tailscale-serve
- https://tailscale.com/docs/reference/tailscale-cli/serve
- https://docs.cloud.google.com/free/docs/free-cloud-features

## 1. Install the matching Kavach apps

Download this ChatGPT release's single `Kavach_<version>.zip` and extract it. Do not mix the Claude/Firebase apps with this implementation.

On Android 11 or newer, install `Android/KavachSender_<version>.apk`. On Windows x64, either install `windows-x64/Kavach_<version>.exe` or use the executable in `portable/`. The Android Receiver is optional. Use the same version for your initial test. Existing `.preview` apps are separate from persistently signed releases.

Windows binaries are not Authenticode-signed. Verify the release source and published checksums rather than disabling system-wide Windows protections. Never install files from an unsolicited message or unknown mirror.

## 2. Connect a private Tailscale network

1. Install Tailscale from its official Windows download and the official Android app store listing. Choose Personal use during signup; do not enter payment details for this setup.
2. Sign in to the same personal Tailscale account on Windows and Android. Complete the Android VPN approval locally. Never send account passwords or login codes to anyone.
3. Confirm both devices are connected in Tailscale. Enable MagicDNS and HTTPS certificates in the Tailscale admin console if requested. A separate VPN may conflict with Tailscale on Android.
4. This setup uses **Tailscale Serve**, which is private to your Tailscale network, not public **Funnel**. Relay Host refuses verification when it detects enabled Funnel configuration. Keep permissions limited to your own approved devices.

## 3. Start Relay Host on Windows

Installed app: Start menu → **Kavach Relay Host**. Portable app: double-click **`portable/Start-Kavach-Relay.cmd`**. The regular Kavach executable still opens Windows Receiver; keep that separate window for receiving data.

In Relay Host, click **2. Start local relay**. It listens only on `127.0.0.1:8765`; it does not open a public or LAN listening port. A random administrator credential is created automatically and protected with your Windows account's DPAPI. You do not need to know, copy or enter that credential.

The window displays a PowerShell command. Open **PowerShell as Administrator** and run that displayed command once. A standard installation uses:

```powershell
& 'C:\Program Files\Tailscale\tailscale.exe' serve --bg --https=443 http://127.0.0.1:8765
```

Approve Tailscale's HTTPS setup in your browser if prompted, then re-run the command if Tailscale requests it. This intentionally configures the root HTTPS route on this PC. If that route already serves another application, do not overwrite it: use a separate Tailscale host or the independently hosted relay path. No insecure/self-signed certificate bypass is used.

Click **4. Verify private HTTPS connection** in Relay Host. It discovers the PC's own `https://<pc>.<tailnet>.ts.net` address and verifies that it reaches this exact running relay. Keep the displayed HTTPS address. Do not replace it with `localhost`, a bare IP, an HTTP URL or a Firebase URL.

On the phone, with Tailscale connected, open that HTTPS address with `/health` appended in a browser. It must return:

```json
{"status":"ok","protocol":1}
```

A successful check on Windows alone is not proof that Android is connected. Perform the phone check before continuing.

## 4. Configure the Android sender

In Relay Host, enter your phone's name and click **5. Create private Android sender setup**. The JSON displayed is a private sender configuration, not a receiver invitation.

Transfer the entire JSON privately to your own phone. Disable Windows clipboard history/cloud synchronization before copying sensitive configuration. The Copy button clears the current clipboard after 30 seconds if unchanged, but it cannot erase clipboard history or copies made by other apps. USB transfer or another trusted private channel can be used; remove temporary transfer copies. Never paste this JSON into GitHub, a support chat, a public document or the receiver invitation field.

Open Kavach Sender on Android. Paste the complete JSON into **Paste private sender setup JSON**, accept the owner-consent checkbox and tap **Connect securely**. Clear the displayed setup in Relay Host once imported. The host does not save a plaintext setup file or keep your group encryption key in relay storage. A new configuration creates a new sender identity; do not repeatedly provision the same phone after every restart.

## 5. Pair Windows Receiver

On the Android sender: **Devices → Pair a receiver → name it My Windows PC → Create invitation**. Privately transfer that new invitation JSON to Windows. It is single-use and expires after ten minutes; it is different from the sender setup.

Open **Kavach Receiver** on Windows: **Devices → paste private receiver invitation JSON → check owner approval → Connect securely**. Create a separate invitation for each additional receiver. Do not reuse the invitation or paste the original sender setup here.

## 6. Prove sharing works

On Android Home, initially enable **Battery percentage** and **Charging status** only, allow Kavach notifications and tap **Start visible sharing**, then confirm. A visible notification with a Stop action must remain present.

On Windows Receiver, press **Refresh** and open **Battery**. Compare the percentage and timestamp, then plug/unplug the charger and refresh again. Test once with the phone on mobile data and the PC on its usual connection, with Tailscale still connected on both. Only after this succeeds, opt into permitted call/SMS categories as needed. Test with harmless data, not OTPs or another person's private messages. Location remains one request, one explicit phone approval; no background-location access is added.

## Restart, stop, revoke and backup

After reboot, reconnect Tailscale, reopen Relay Host and click Start. Existing host state and pairings are retained; you should not need to create another sender. Reopen Kavach Sender and manually restart visible sharing. Keep Windows Receiver open to receive updates. Do not change the Tailscale machine name/domain while devices are paired.

Stop on Android halts collection; **Stop local relay** or closing Relay Host stops relay access. The persistent Tailscale Serve route is not automatically changed. To remove this PC's HTTPS route, run in Administrator PowerShell:

```powershell
& 'C:\Program Files\Tailscale\tailscale.exe' serve --https=443 off
```

Do not reset unrelated Tailscale services. No auto-start or silent resume is installed. To revoke a receiver, use **Android Sender → Devices → Manage / revoke receivers**; this blocks future access but cannot recall data previously copied to that receiver.

State lives in `%LOCALAPPDATA%\Kavach\relay`. Back it up securely while Relay Host is stopped. `host.dpapi` is tied to your Windows account; a raw folder copy to another PC/account is not a supported migration. Do not delete it to troubleshoot: losing protected credentials or encrypted device keys may require complete re-pairing. Corrupt or missing host credentials fail closed, without silently resetting data.

## Troubleshooting and acceptance boundary

| Symptom | Check |
|---|---|
| Tailscale not found or not connected | Install the official Windows app and sign in; connect the phone to the same network. |
| HTTPS verification fails | Run Serve as Administrator; approve HTTPS; confirm the address reaches this PC and port 8765 is not occupied. |
| Windows passes but phone `/health` fails | Check phone Tailscale/VPN connection and device access permissions. |
| Invitation rejected | Generate a fresh invitation on Android; it may have expired or already been consumed. |
| Connected but no readings | Enable Battery/Charging and Start visible sharing; permit notifications; leave the host awake. |
| Already connected to another phone | Revoke/forget the old connection intentionally before pairing another; forgetting deletes local receiver cache. |
| Old values remain after host stops | Values are cached, not live. Inspect timestamps; reconnect and refresh. |
| Different relay already uses HTTPS port 443 | Do not overwrite that Serve route. Use a separate host or the original hosted-server option. |

Automated tests exercise real loopback HTTP, encrypted event delivery, persistence, revocation, host UI creation and Windows DPAPI in the packaged executable. They do **not** prove a live Tailscale certificate, Android permissions, phone pairing, OEM background behavior or your physical devices. Record your device/OS/app versions and the battery/charging results before using real data.
