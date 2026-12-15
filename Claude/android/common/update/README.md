# Kavach update (shared by Kavach Kid and Kavach Family)

Source set compiled into both Android apps (`sourceSets` in each
`app/build.gradle.kts`). Package `com.krishna.kavach.update`.

| SrNo. | File | Job |
|---|---|---|
| 1 | `Versions.kt` | x.y.z compare |
| 2 | `UpdateManifest.kt` | Parses `latest.json` from this repo's own GitHub Releases; accepts downloads only from release `claude-v<that version>` |
| 3 | `UpdateClient.kt` | Downloads the manifest and the APK (SHA-256 checked) |
| 4 | `UpdatePrefs.kt` | Daily-check switch, notify switch, last found update |
| 5 | `Updater.kt` | Check now / daily WorkManager job / install via the system installer |
| 6 | `UpdateWorker.kt` | The daily job; notifies once per new version |
| 7 | `UpdatePanel.kt` | The "Updates" section both apps show |

Feed: `https://github.com/krishnabhunia/kavach-android-windows-app/releases/download/claude-feed/latest.json`,
published by `claude-release.yml` on every release (since 1.19.1; the repo is public, so no second repo is needed). Android itself refuses an
update signed with a different key, and the APK's SHA-256 must match the feed.
