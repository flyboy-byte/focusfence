# F-Droid playbook

**Status (2026-12-14): scoped, nothing submitted.** App ID `com.flyboybyte.focusfence`. Licence `AGPL-3.0-only`
(D-050). Background and policy notes: [plan 11](plans/11-fdroid.md).

## Blockers

| # | Blocker | Fix |
|---|---|---|
| 1 | The published APK (4.3.2) carries Google's "dependency metadata" signing block; `fdroid scanner` fails it | `android { dependenciesInfo { includeInApk = false; includeInBundle = false } }` |
| 2 | Automatic update checks must be opt-in | On `main`, needs a release |
| 3 | Under 6 months of public development (since 2026-07-23) | Wait until 2027-01-23, or meet an exception: proven users, or an author with another app on F-Droid. disc-tracker's recipe is merged but **not listed**: its builds ran out of memory, an Expo-specific cause that doesn't apply here (checked 2026-12-14; [its fix notes](https://github.com/flyboy-byte/disc-tracker/pull/1), recipe change not yet submitted) |

## Checked (2026-12-14)

| Check | Result |
|---|---|
| Two clean unsigned release builds, different folders, JDK 21, one machine | Byte-identical (56,974,067 bytes) |
| `fdroid scanner` on the source with a one-block recipe | No problems (it removes the Gradle wrapper itself); the models were not flagged |
| `fdroid scanner` on the published APK | One problem: the extra signing block |
| Size | 57 MB: models 28 MB, native libraries 19 MB (four ABIs, of which x86 and x86_64 are 12 MB), dex 13 MB |

Not checked: the build on F-Droid's own server (Debian, its JDK), a signed build against an unsigned one, how reviewers
treat the bundled models.

## Before the first submission

1. Add `dependenciesInfo` (blocker 1). Signing-related, so a PR. Check the next signed APK with `fdroid scanner`.
2. Match the JDK: the release workflow builds with Temurin 17; test with 17, not 21.
3. Release it (blocker 2).
4. Store text and pictures in `fastlane/metadata/android/en-US/` (drafts in commit `0b0e16d`), screenshots with made-up
   data only. Say what the VPN, accessibility, screenshots, usage access and device admin are for, that everything is
   optional except the filter, and that a server is optional and self-hostable.
5. Decide ABIs: keeping x86 costs 12 MB; dropping it in release only leaves CI's emulator job as it is.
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

## Releasing once listed

Bump `versionCode`/`versionName` and add `fastlane/.../changelogs/<code>.txt` → push, no tag → fork build → sign its
unsigned APK → GitHub release (creates the tag) → the recipe's verified build → check the listing days later. Report
the fork pipeline, the build server log and the listing separately.

## Reviewer requests

None yet.

## Attempt log

| Attempt | Change | Result |
|---|---|---|
| 2026-12-14 local double build | none | identical |
