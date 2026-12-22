# F-Droid playbook

**Status (2026-12-22): submitted, [MR 63472](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/63472), updated to 4.8.3 (R8 on, linsui's request; reviewer says mostly ready, testing queue is long); waiting for review.** The maintainer's other apps are listed, so the six-month rule has its exception (declared in the MR). App ID `com.flyboybyte.focusfence`. Licence `AGPL-3.0-only`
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

## Submitted (2026-12-21)

Everything the first submission needed is done: the 6-month rule's exception (declared in the MR), `dependenciesInfo`,
the opt-in updater, store text and five screenshots in `fastlane/` (drawn by `StoreShots`), a build F-Droid reproduces,
and the recipe. The recipe is in the fork, branch `focusfence-new`, and in the MR; this is its shape:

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

### Open, and what we'd do if a reviewer asks

| Possible ask | State | Answer |
|---|---|---|
| Turn on R8 (Disc Tracker's reviewer did) | Tried 2026-12-21: `isMinifyEnabled = true` builds with no warnings, 41.0 MB instead of 44.8, TensorFlow Lite's JNI classes keep their names. **Not run on a phone.** 2026-12-22: linsui asked for it in MR 63472; two clean release builds are byte-identical; committed on branch `app-next` (cf5f5be), replied in the MR. Next: the maintainer tries an `-rc`, release 4.8.2, update the MR. | Enable in an `-rc`, the maintainer tries it, then a release; build twice and `cmp` before. |
| Take the updater out of the F-Droid build | Opt-in, asks first, says no store checks it. Offered in the MR. | A flavour or build-time removal changes the recipe (`gradle: [fdroid]`) and the byte match: do it only if asked. |
| An anti-feature | None declared. Possible reading: `NonFreeNet` for the public DNS fallback (see the contacts table). | Accept it rather than argue, if they say so. |
| The "New App" label | The MR template's `/label` didn't apply (no rights on their project). | A maintainer adds it. |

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

- **Run 2, 4.8.2 (R8, `aa06e96`, pipeline 3234280540):** all jobs passed, binary compared with the supplied reference. F-Droid's unsigned APK had the same hash as a local build before the tag.

- **Run 2, 4.8.3 (R8 plus a keep rule for TensorFlow Lite, `40084bb`, pipeline 3235357453):** all jobs passed, binary compared with the reference. F-Droid's unsigned hash matched a local build before the tag.

## While the MR is open

- **No app changes on `main`** (maintainer, 2026-12-21: the review was of 4.8.1, since 2026-12-22 of 4.8.3). App work goes on a branch (`app-next`) and
  waits for the merge. Docs, tests, `server/` and tools may still land on `main`: the recipe points at one commit, and
  `server-v*` tags don't match its tag pattern.

- A new app release means updating the MR's recipe to it (version, code, full commit hash), replacing the old block.

## Rules while listed (D-058)

Why: F-Droid builds our source itself, from a tag, days after we publish, and users there are days to weeks behind. A
mistake we ship can't be recalled from them, only fixed by a later version. So the store is a second channel with its
own rules, and GitHub stays the fast one.

**Never change (each would need a new MR, or can't be undone)**

| Thing | Why |
|---|---|
| The signing key | F-Droid ships *our* signature; a new key stops every installed copy updating. Backed up, never in the repo. |
| The application ID | A different ID is a different app to the store. |
| Tag form `vX.Y.Z-accountable`, and no other tag of that form on non-app commits | The bot's `UpdateCheckMode` matches it (`server-v*` and `-rc` tags don't match, so they are ignored). |
| The APK's file name `focus-fence-accountable-v<tag>.apk` | The recipe's `Binaries` URL is built from it. |
| `versionCode` / `versionName` as literals in `app/build.gradle.kts`, versionCode always rising | The bot reads them from that file at each tag. |
| Build inputs: Gradle project in `app/`, only `google()` and `mavenCentral()`, no product flavours, `vcsInfo.include = false`, release `abiFilters` | Any of these changes F-Droid's bytes or its recipe. A change here means a fork run first (below). |

**Never add without the maintainer saying so (reviewers compare these with what the app does)**

- A permission, an exported component, a new network host, or a new model or list and its licence. The existing pages
  already fail a test for these (`AuditPageTest`, `PermissionsPageTest`, `NetworkContactsTest`); the new thing is that a
  reviewer or tester will also read them, so each needs a plain reason in `docs/audit.md`.
- Anything that contacts a server by default, sends data without a switch, or downloads code without asking
  (anti-features `Tracking`, `NonFreeNet`). Off by default, asked once, plain words: that is what the updater has.
- A closed library, Play Services, Firebase, analytics or ads. They would end the listing.

**Each release**

1. The release commit also adds `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (plain text, 500
   characters at most, what a person would notice). `tools/check_release.py` fails without it.
2. Push the release commit; wait for green CI.
3. **Fork run before the tag.** In `~/projects/fdroiddata`, branch `focusfence-new` (or a fresh one from `upstream/master`),
   set the block to the new version, code and the release commit's full hash, push. The `fdroid build` job must pass.
   Then, after tagging, compare: F-Droid's unsigned APK against the published one with `apksigcopier` (what the run 2
   check did). A byte difference means something in the build changed; fix it before it reaches the store.
4. Tag. `release.yml` signs and publishes; their bot adds the block within about a day and the build server builds it.
5. A few days later: `~/.claude/skills/fdroid/scripts/fdroid-status.sh com.flyboybyte.focusfence`. Report the fork
   pipeline, the build server log and the listing separately.

**Testing and urgent fixes**

- Test builds go out as `vX.Y.Z-rc1-accountable` (a pre-release; F-Droid ignores it). Tag the real release on the same
  commit once it has been tried. Nothing reaches the store untried.
- A serious bug: ship the fix on GitHub at once (`releases/latest` and the updater serve it), and say so in the release
  notes. F-Droid follows on its own timing. Don't try to hurry the store.
- A bad version already on F-Droid can't be pulled by us. The fix is the next version (D-030, no downgrades). A recipe
  problem is fixed by a small MR to their repo, from the fork, with the build log linked.

**Phones and the server run behind each other**

- Assume a phone skips versions: a migration must work from any older version, not only the last one.
- Server first, then the app (as now). The protocol window (`dns/Protocol.WINDOW`, D-041) now matters for longer: a
  store user may be several releases behind, so don't narrow the window for months after raising `LEVEL`.
- Someone who installs from F-Droid and also turns on our updater would get GitHub's APK: the same key, so it works.
  The updater stays off by default.

**Review of the listing itself**

- A reviewer's request goes in "Reviewer requests" below with the answer, before the next push. A new release while the
  MR is open means updating the MR to it.
- After merge the maintainers may edit the recipe. Fetch `upstream/master` before every fork branch and copy from the
  merged recipe, not an old branch.

## Reviewer requests

| Date | Asked | Answer |
|---|---|---|
| 2026-12-22 | linsui: enable R8 | Done in 4.8.2; 4.8.3 keeps TensorFlow Lite's classes whole. MR updated, all jobs green |
| 2026-12-22 | linsui: "mostly ready", they'll test it later and merge if it works; update the MR if a new version is released; testing other waiting MRs helps the queue | Nothing due. MR is at 4.8.3 |

## Attempt log

| Attempt | Change | Result |
|---|---|---|
| 2026-12-14 local double build | none | identical |
| 2026-12-21 signature-copy rehearsal, JDK 21, throwaway key | `vcsInfo.include = false`, no x86 | the signature from Gradle's signed APK copied onto the unsigned one (apksigcopier) verifies and gives the identical file, so an APK signed by `release.yml` can be the reference |
