# F-Droid playbook

**Status (2026-12-21): submitted, [MR 63472](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/63472), for 4.8.1; waiting for review.** The maintainer's other apps are listed, so the six-month rule has its exception (declared in the MR). App ID `com.flyboybyte.focusfence`. Licence `AGPL-3.0-only`
(D-050). Background and policy notes: [plan 11](plans/11-fdroid.md).

## Blockers

| # | Blocker | Fix |
|---|---|---|
| 1 | ~~The extra signing block~~ Fixed in 4.6.0; CI's `release-apk` job runs `fdroid scanner` on every change. APKs up to 4.5.0 carry Google's "dependency metadata" signing block; `fdroid scanner` fails it | `android { dependenciesInfo { includeInApk = false; includeInBundle = false } }` (tried in a scratch copy signed with a throwaway key: scanner passes) |
| 2 | ~~Automatic update checks must be opt-in~~ | Released in 4.4.0 |
| 3 | ~~Under 6 months of public development (since 2026-07-23)~~ The exception for an author with another app on F-Droid now applies: the maintainer's disc-tracker is listed (2026-12-21). It would otherwise have waited until 2027-01-23 | ~~Wait, or meet an exception~~. Original note: disc-tracker's recipe is merged but **not listed**: its builds ran out of memory, an Expo-specific cause that doesn't apply here (checked 2026-12-14; [its fix notes](https://github.com/flyboy-byte/disc-tracker/pull/1), recipe change not yet submitted) |

## Checked (2026-12-14)

| Check | Result |
|---|---|
| Two clean unsigned release builds, different folders, JDK 21, one machine | Byte-identical (56,974,067 bytes) |
| `fdroid scanner` on the source with a one-block recipe | No problems (it removes the Gradle wrapper itself); the models were not flagged |
| `fdroid scanner` on the published APK | One problem: the extra signing block |
| Size | 57 MB: models 28 MB, native libraries 19 MB (four ABIs, of which x86 and x86_64 are 12 MB), dex 13 MB |

Not checked: the build on F-Droid's own server (Debian, its JDK), JDK 17 (not installed here), a signed build compared
with F-Droid's unsigned one, how reviewers treat the bundled models.

## Permissions in the release APK

| Permission | Why (for the description and reviewers) |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | DNS forwarding, block lists, partners, updates |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK` | The filter keeps running and comes back after a restart |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Optional prompt so Android doesn't pause the filter |
| `POST_NOTIFICATIONS` | Alerts and the capture indicator |
| `PACKAGE_USAGE_STATS` | Which app is in front, for the on-phone record |
| `REQUEST_INSTALL_PACKAGES` | The opt-in updater |

VPN, accessibility and device admin are services declared by the app, granted by the person in Android's settings.

## What the app contacts, and the anti-feature reading

| Contact | When | Reading (not a reviewer's ruling) |
|---|---|---|
| The network's DNS; Cloudflare or Google DoH as fallback; Cloudflare for Families or Quad9 if chosen | Filter on | Possible `NonFreeNet` question; the filter doesn't depend on any one of them |
| `raw.githubusercontent.com` (HaGeZi lists; data, not code) | Only after "Download block lists" is turned on (off by default; adult and bypass lists are built in) | Nothing happens before a choice. Full table: [`network.md`](network.md) |
| `api.github.com`, `github.com` | Only if update checks are on, or on Check now / What's new | Covered by opt-in |
| A partner server the person enters | Partners set up | No default server, self-hostable: no `TetheredNet` |

## Store text (proposed)

The drafts in `0b0e16d` still fit, with these changes: title `Focus Fence` (was "Focus Fence AC"); short description
`Block porn. Stay accountable. Filter, on-device checks, trusted partners.` (73 characters); add a line that update
checks are off until turned on; drop "with their licences in the app" unless that is checked.

## Before the first submission

1. ~~Add `dependenciesInfo` (blocker 1).~~ Done 2026-12-15. Check the next signed release with `fdroid scanner --exit-code`
   (without the flag it reports problems and still succeeds).
2. Match the JDK: the release workflow builds with Temurin 17; test with 17, not 21.
3. Release it (blocker 2).
4. Store text and pictures in `fastlane/metadata/android/en-US/` (drafts in commit `0b0e16d`), screenshots with made-up
   data only. Say what the VPN, accessibility, screenshots, usage access and device admin are for, that everything is
   optional except the filter, and that a server is optional and self-hostable.
5. ~~Decide ABIs~~ x86 and x86_64 dropped from release builds in 4.8.1 (57 to 45 MB); debug builds keep them for CI's emulator.
6. Recipe in a fork of `fdroiddata`, with `UpdateCheckMode: Tags` limited to app tags (`server-v*` tags also exist):

```yaml
Categories: [Internet, Security]
License: AGPL-3.0-only
RepoType: git
Repo: https://github.com/flyboy-byte/focusfence.git
Binaries: https://github.com/flyboy-byte/focusfence/releases/download/v%v/focus-fence-accountable-v%v.apk
Builds:
  - versionName: X.Y.Z-accountable
    versionCode: N
    commit: <full SHA>
    subdir: app
    gradle:
      - yes
AllowedAPKSigningKeys: 2ca769a523a0cf41bcba67abadc71c5abe5daddfeb130665f853c84476098671
AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[\d.]+-accountable$
```

7. Reproducible signing, two runs: F-Droid builds unsigned, we sign **that** file and publish it, then F-Droid verifies.
   Never attach a locally built APK as the reference. This changes how releases are signed: `release.yml` builds and
   signs today. Needs both maintainers' yes.
8. Run `check-fastlane.py` and `check-recipe.py` (the `fdroid` skill's scripts) before opening the merge request.

## Ready (2026-12-21)

- `fastlane/metadata/android/en-US/`: title, short and full description, `changelogs/84.txt`, the icon (512 px, the launcher's green) and five screenshots, the app's real screens in the Nord theme with made-up data, drawn by `StoreShots` (`FF_STORE_SHOTS=1 ./gradlew testDebugUnitTest --rerun --tests '*StoreShots*'`; look at them before committing). `check-fastlane.py . 84` passes. Add the next release's `changelogs/<code>.txt` in each release commit.
- Recipe draft (lints clean apart from a missing `AuthorName`; its `commit:` is the 4.8.0 tag's commit and must be replaced by the commit F-Droid will build, a tag of the release that carries `fastlane/`):

```yaml
Categories: [Digital Wellbeing, DNS & Hosts]
License: AGPL-3.0-only
AuthorName: flyboy-byte
WebSite: https://flyboy-byte.github.io/focusfence/
SourceCode: https://github.com/flyboy-byte/focusfence
IssueTracker: https://github.com/flyboy-byte/focusfence/issues
AutoName: Focus Fence
RepoType: git
Repo: https://github.com/flyboy-byte/focusfence.git
Binaries: https://github.com/flyboy-byte/focusfence/releases/download/v%v/focus-fence-accountable-v%v.apk
Builds:
  - versionName: X.Y.Z-accountable
    versionCode: N
    commit: <full SHA>
    subdir: app
    gradle: [yes]
AllowedAPKSigningKeys: 2ca769a523a0cf41bcba67abadc71c5abe5daddfeb130665f853c84476098671
AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[\d.]+-accountable$
CurrentVersion: X.Y.Z-accountable
CurrentVersionCode: N
```

Still needed, each outward or key-touching, so each waits for the maintainer: a GitLab account and public fork of fdroiddata; the two-run reference signing (F-Droid's unsigned build signed with the release key, which means using the key); and a release that carries `fastlane/` for the recipe's commit.

## Fork runs (2026-12-21)

Fork `flyboy-byte/fdroiddata`, branch `focusfence-new`; the recipe there is the one to copy, not the draft above.

- **Run 1, 4.8.0:** all jobs passed. F-Droid's APK differed from ours only in `META-INF/version-control-info.textproto`.
- **Run 1, 4.8.1 (`589a47f`):** build passed. The APK `release.yml` signed and published is byte-identical to F-Droid's
  unsigned one after the signature is copied (apksigcopier), so releases need no separate signing step.
- **Format:** `fdroid rewritemeta` in their CI wants categories in alphabetical order, the key on one line and a long
  `Binaries` URL on the next line. The local `fdroid` wraps the key; don't take that change.

- **Run 2, 4.8.1, with `Binaries` (pipeline 3229722690):** all jobs passed; the build log says "compared built binary to
  supplied reference binary successfully". The report's only notes above "info" are the `INTERNET` and install
  permissions and no R8, each explained in the MR.

## While the MR is open

- A new app release means updating the MR's recipe to it (version, code, full commit hash), replacing the old block.
- Offered in the MR if a reviewer asks: taking the updater out of the F-Droid build, and turning on R8 (untested with
  TensorFlow Lite on a phone).

## Releasing once listed

As in AGENTS.md, plus `fastlane/.../changelogs/<code>.txt` in the release commit. `release.yml` signs an APK that F-Droid
can reproduce, and their bot picks up the tag. Before tagging, a fork build of the release commit catches a mismatch
early. Report the fork pipeline, the build server log and the listing separately.

## Reviewer requests

None yet.

## Attempt log

| Attempt | Change | Result |
|---|---|---|
| 2026-12-14 local double build | none | identical |
| 2026-12-21 signature-copy rehearsal, JDK 21, throwaway key | `vcsInfo.include = false`, no x86 | the signature from Gradle's signed APK copied onto the unsigned one (apksigcopier) verifies and gives the identical file, so an APK signed by `release.yml` can be the reference |
