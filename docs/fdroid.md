# F-Droid

**Status (2026-12-07): prepared, not submitted.** The `fdroid` build, store text and recipe draft are in the repo; the
maintainer opens the fdroiddata MR. Plan 11 is the background; plan 23 is where this was built.

| | |
|---|---|
| App ID | `com.flyboybyte.focusfence` (plan 23: F-Droid reads `app.focusfence.accountable` as a domain nobody here owns) |
| Build | flavour `fdroid`: `./gradlew assembleFdroidRelease`, checked by `tools/check-fdroid.sh` (also in CI) |
| Signing | reproducible, our own key, the one every release uses (README → Install) |
| Cert SHA-256 | `2ca769a523a0cf41bcba67abadc71c5abe5daddfeb130665f853c84476098671` |
| Store text | `fastlane/metadata/android/en-US/` (checked with the fdroid skill's `check-fastlane.py`) |
| Fork / branch | not made yet |

## The two builds

| | `github` | `fdroid` |
|---|---|---|
| Updates | itself, from GitHub releases (`src/github/.../update/`) | from F-Droid; `src/fdroid/.../update/` are do-nothing stand-ins |
| Install permission | yes | no (checked) |
| App ID | `app.focusfence.accountable` until the move below, then `com.flyboybyte.focusfence` | `com.flyboybyte.focusfence` |
| Release asset | `focus-fence-accountable-<tag>.apk` | `focusfence-fdroid-<version>.apk` (never offered by the updater: `UpdateCheck.isOurApk`) |

## Moving GitHub users to the new ID (do in this order)

An app can't change its ID in place. So:

1. **Bridge release** under the old ID (next GitHub release). Its updater accepts an APK with the new ID and the same
   signer (`UpdateCheck.acceptsPackage`), installs it next to itself and opens it (`Installer.moved`).
2. **Then flip the GitHub build:** `applicationId = "com.flyboybyte.focusfence"` in `defaultConfig`, drop it from the
   `fdroid` flavour, and release. Old-ID phones that update get the new app installed alongside.
3. The new app's Home shows "The old Focus Fence app is still installed" until it's gone. The owner turns off the old
   app's uninstall protection and uninstalls it.

What does not move: settings, rules, logs and partners. The new app is a new device to the server; partners join it
again by invite. (A settings export/import would soften this; not built.)

## Recipe draft (`metadata/com.flyboybyte.focusfence.yml`)

Check against fdroiddata's current `templates/` and recent plain-Gradle recipes before opening the MR; let fork CI's
`rewritemeta` decide formatting.

```yaml
Categories:
  - Security
License: AGPL-3.0-only  # check: the repo says AGPL-3.0 without a version rule; agree -only or -or-later
AuthorName: Focus Fence contributors
SourceCode: https://github.com/flyboy-byte/focusfence
IssueTracker: https://github.com/flyboy-byte/focusfence/issues
Changelog: https://github.com/flyboy-byte/focusfence/blob/HEAD/CHANGELOG.md

AutoName: Focus Fence AC
RepoType: git
Repo: https://github.com/flyboy-byte/focusfence.git
Binaries: https://github.com/flyboy-byte/focusfence/releases/download/v%v/focusfence-fdroid-%v.apk

Builds:
  - versionName: X.Y.Z-accountable
    versionCode: NN
    commit: <full 40-character SHA of the tag>
    subdir: app
    gradle:
      - fdroid

AllowedAPKSigningKeys: 2ca769a523a0cf41bcba67abadc71c5abe5daddfeb130665f853c84476098671

AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[0-9.]+-accountable$
CurrentVersion: X.Y.Z-accountable
CurrentVersionCode: NN
```

If the scanner flags the bundled models, add a `scanignore` for exactly `app/src/main/assets/classifier`, with the
reason (free models, licences shipped next to them, `tools/convert_*_model.py`). Never a broad one.

## Release runbook, once on F-Droid

1. Bump the version; add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (500 characters at most);
   merge; **don't tag yet**.
2. Fork CI, run 1: take the unsigned `fdroid` APK it built (fdroid skill: `fetch-ci-apks.sh`).
3. Sign it with the release key (`sign-reference.sh`: checks the cert against `AllowedAPKSigningKeys` first).
4. `gh release create vX.Y.Z-accountable --target <sha>` with **both** APKs: the GitHub build and
   `focusfence-fdroid-X.Y.Z-accountable.apk`. That makes the tag with the files already there.
5. Fork CI, run 2 must pass the byte comparison. Then checkupdates does the rest; check days later with
   `fdroid-status.sh` and `https://monitor.f-droid.org/builds/log/com.flyboybyte.focusfence/<code>`.

`release.yml` builds the GitHub APK on the tag; the F-Droid reference is uploaded by step 4, so the workflow must not
create the release before it exists (decide when building the first one: a `workflow_dispatch` job that signs an
uploaded unsigned APK keeps the key off laptops).

## Open before the MR

| Item | Who |
|---|---|
| 4–8 phone screenshots on a clean test profile (no real sites, names or partner data) into `images/phoneScreenshots/` | the maintainer's phone |
| License: `-only` or `-or-later` | both copyright holders |
| First two-run release (needs the release key) | the maintainer |
| Phone check of the `fdroid` APK: installs, runs, never contacts GitHub (watch with PCAPdroid) | the maintainer's phone |
| Bridge release, then the GitHub flip (above) | release time |

## Attempt log (reproducibility)

| # | Change | Result |
|---|---|---|
| — | `vcsInfo.include = false` on release builds (AGP's VCS file differs per checkout) | not yet tried on fork CI |
