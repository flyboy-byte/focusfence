# Check it yourself: permissions and promises

**Last checked 2026-12-15 against the code of 4.6.0.** Each row names the code that does it and the test
that proves it. "No test" means exactly that: read the code. `AuditPageTest` and `PermissionsPageTest` fail if the app
asks for a permission that isn't here, or if this page names a file or test that no longer exists.

Who could still get around these promises, and how: [`threat-model.md`](threat-model.md). Connections:
[`network.md`](network.md).

## Permissions

Everything in the installed app's manifest, including what libraries add.

| Permission | Used for | Asked |
|---|---|---|
| `INTERNET` | Passing lookups on, and the connections in `network.md` | at install |
| `ACCESS_NETWORK_STATE` | Finding the network's own DNS server | at install |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | The filter keeps running, with its notification | at install |
| `RECEIVE_BOOT_COMPLETED` | Starting the filter after a restart if it was on | at install |
| `WAKE_LOCK` | Added by Android's WorkManager library, which runs the check-ins | at install |
| `POST_NOTIFICATIONS` | Alerts, and the notice that screen checks are on | you are asked |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Asking Android not to pause the filter | you are asked, optional |
| `PACKAGE_USAGE_STATS` | Which app is in front, for the record and app time | in Android's settings, optional |
| `REQUEST_INSTALL_PACKAGES` | Installing an update you tapped; Android asks again | you are asked, only for updates |
| `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Added by an Android library so other apps can't send ours messages. Grants nothing | never |

Three more are services you turn on in Android's own screens: the **VPN** (the filter), **accessibility** (sections of
sites, blocked apps, screen checks) and **device admin** (a notice before uninstalling; it holds no powers).

Not asked for: location, contacts, camera, microphone, files, phone, SMS, or the list of all installed apps.

## Promises

| Promise | Code | Proof |
|---|---|---|
| Only DNS goes through the VPN | `DnsVpnService.kt` | `AuditPageTest` (the only routes are its two DNS addresses) |
| No connection of its own until you turn something on | `Connections.kt` | `NetworkContactsTest`, `ConnectionsTest` |
| No plain-HTTP address in the app | all of it | `NetworkContactsTest` |
| Android backup and device transfer are off | `AndroidManifest.xml` | `AuditPageTest` |
| Password, PIN and code fields are never read | `SecretFields.kt`, `TextCapture.kt` | `SecretFieldsTest` |
| A picture sent to partners is at most 48 pixels | `ShotBlur.kt` | `ShotBlurTest` |
| An automatic picture waits 10 minutes for your note | `AutoShare.kt` | `AutoShareTest` |
| Pictures kept for your review go after 7 days or past 40 | `ReviewPolicy.kt` | `ReviewPolicyTest` |
| Reports are encrypted on the phone; the server can't open them | `ReportSeal.kt` | `ReportSealTest`, `ServerTest` |
| The report key goes only to a device you were told about | `SealPins.kt`, `SyncWorker.kt` | `SealPinsTest` (a swapped key is refused) |
| A removed partner can't open later reports | `SyncStore.kt` | `PartnerFlowTest` |
| A new phone takes over only with the old phone's signature, or a partner's device that holds its key | `Moves.kt`, `PhoneMove.kt` | `PhoneMoveTest` |
| Pausing blocking lasts 10 minutes, keeps logging, and tells partners if a risky site opens | `Pause.kt`, `PauseStore.kt` | `PauseTest` |
| A phone the operator deletes stops reading its group | `Store.kt` | `GroupsTest` |
| Alerts name an app or a category, never a site or the words | `Digest.kt` | `DigestTest`, `AutoShareTest` |
| The server keeps reports 9 days and alert lines 14 | `Store.kt` | `ServerTest` |
| The server never stores the activity log | `Main.kt` | `ServerTest` |
| A partner's note is readable only on your phone | `Replies.kt` | `RepliesTest`, `ServerTest` |
| Crash and error records keep no messages, paths or keys | `Faults.kt` | `FaultsTest` |
| A bug report holds numbers only | `BugReport.kt` | `BugReportTest` |
| An update must come from this repo, be newer and have the same signer | `Installer.kt`, `UpdateCheck.kt` | `UpdateCheckTest` covers the source, version and signer rules |
| The app never stops you uninstalling it | `device_admin.xml` | `AuditPageTest` (the admin asks for no policies) |
| Only what Android requires is open to other apps | `AndroidManifest.xml` | `AuditPageTest` |

## Promises with no test

| Promise | Where to read it |
|---|---|
| A notice always shows while screen checks are on | `CaptureIndicator.kt`: shown whenever either check is on, no setting hides it |
| Screenshots are scored on the phone and the clear image is never uploaded | `ScreenCapture.kt`; the only picture upload is `serverShares` in `SyncWorker.kt` |
| Logs leave only when you export them | `DiagnosticsActivity.kt`, and `file_paths.xml` for what can be shared |
| Goal text goes only into the encrypted report | `serverReport` in `SyncWorker.kt` |
| The activity log stays under about 32 MB | `EventLog.kt`: four files of 8 MB |
| The report's web view contacts only the partner's server | `PartnerReportActivity.kt`, and two switches in `AndroidManifest.xml` |

## Try it

1. `./gradlew testDebugUnitTest` runs the app's tests, `./gradlew -p server test` the server's.
2. Watch the connections of a fresh install: the last section of [`network.md`](network.md).
3. Settings → Connections shows when each kind last happened.
