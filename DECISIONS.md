# DECISIONS

Numbered log of *why*. [`STATE.md`](STATE.md) carries the status; this carries the reasoning, so it doesn't
have to be re-derived or re-argued.

Format: decision, date, reasoning, and what would reopen it.

---

## D-001 — The VPN routes DNS only, and never widens

*Decided: 2026-07-23 (in code, by @sidewinderzz). Recorded: 2026-08-14.*

The tunnel adds `/32` and `/128` routes for its own two synthetic DNS servers. All other traffic
takes the ordinary network path and never enters the process.

**Why:** it is the entire reason battery and throughput cost are negligible, and it means the app
never has the *ability* to see user traffic — a privacy property enforced by architecture rather
than by promise.

**Reopens if:** a validated requirement is impossible without it. Not before. "It would let us
block more" is not sufficient — all four audits independently reject full-TUN filtering.

## D-002 — `dns/` stays free of Android types

*Decided: 2026-07-23 (in code). Recorded: 2026-08-14.*

`Blocklist`, `BlockRule`, `Dns`, `Packets`, `UrlFilter`, `UsageTracker`, `StrictLock`,
`StatsCodec`, `HostsParser` import nothing from Android; callers inject clocks and timestamps.

**Why:** the whole decision surface is testable as plain JUnit with no emulator. This is the only
reason there is any automated coverage at all.

**Reopens if:** never, as stated. New decision logic goes in `dns/`.

## D-003 — Blocked queries are answered `0.0.0.0`/`::`, not NXDOMAIN

*Decided: 2026-08-13, commit `0552f11`. Recorded: 2026-08-14.*

**Why:** a bare NXDOMAIN carries no SOA record, so clients treat it as uncacheable and re-ask
continuously — measured waking the service thousands of times a day. Block answers now carry an
explicit TTL: 1 hour for ads and DoH guards, 60 seconds for user rules (which change with
schedules and budgets). *Ads are 60 seconds since D-051.*

**Note:** the README and `DnsVpnService.kt:47-48` still say NXDOMAIN. That stale text is what led
all five external audit documents to describe the block path wrongly. **Any proposal to "restore
correct NXDOMAIN behaviour" is re-introducing a fixed battery regression.**

## D-004 — Research and opinion live in `docs/`, never in auto-loaded files

*Decided: 2026-08-13, PR #9.*

`CLAUDE.md` is descriptive only — architecture, commands, invariants, no proposals. All findings,
audits and plans live under `docs/`, which no tool loads automatically.

**Why:** `CLAUDE.md` loads into every Claude session in this repo, including @sidewinderzz's. A
contributor's opinions about direction shouldn't silently steer the maintainer's sessions.

## ~~D-005 — Personal branches integrate on `shareddev`; `main` is releases only~~ — superseded by D-022 (2026-11-23)

*Decided: 2026-08-14, by @flyboy-byte. Revised twice on 2026-08-15.*

Went through three shapes in one day, kept here because the reasoning at each step is worth
having:

1. **A single shared `dev`, feature branches off it, PR to `main`.** The original plan. Never
   really exercised as designed.
2. **Personal branches (`logandev`, `shelbydev`) straight to `main`, no shared branch.** Tried
   after the first real two-person round — `shelbydev` fast-forwarded into `logandev`, which
   merged into `main` with zero conflicts, so the shared branch looked unnecessary.
3. **`main` → `shareddev` → `{logandev, shelbydev}` — the current shape.** @flyboy-byte's call:
   put a shared integration branch back between the personal branches and `main`, so `main` stays
   releases-only and integration testing has a home that isn't the release branch itself. All
   three branches sat at the same commit (`60724f4`) when `shareddev` was created, so nothing
   moved — this only changes where the *next* round of work lands.

**Consequence:** personal branches fork from and merge back into `shareddev`, not `main`.
`shareddev` merges to `main` deliberately, at release points — not on every sync. `main` is never
committed to directly (restoring the original D-005 intent, just with two personal branches
feeding it through one gate instead of many).

## D-006 — "Finished" means a public GitHub Release

*Decided: 2026-08-14, by @flyboy-byte.*

A signed, installable APK attached to a GitHub Release that a stranger can download and use —
not a CI artifact for the two of us.

**Why it matters beyond packaging:** it changes the standard of proof for the docs. Inaccurate
README claims stop being stale comments and become claims made to strangers about an app that
asks for VPN and Accessibility permissions. See `docs/archive/infrastructure.md` R6 and `docs/archive/risks.md`.

## D-007 — @flyboy-byte decides scope; the original idea is preserved

*Decided: 2026-08-14.*

Focus Fence is @sidewinderzz's project and idea. @flyboy-byte decides direction and scope going
forward, and the original premise — a self-control tool for user-chosen sites, fully on-device,
cheap to run — is kept rather than replaced.

**Consequence:** proposals that redefine what the app *is* need an explicit decision entry here,
not just a roadmap line. `docs/audits/01-product-definition.md` proposes exactly such a
redefinition ("the broad thesis is falsified, a narrower one survives"); that is an outside
reviewer's preference, and it has **not** been adopted.

## D-008 — General FOSS tool, opinionated by one use case

*Decided: 2026-08-14, by @flyboy-byte. Full text in `docs/archive/overview.md` § Product intent.*

Focus Fence is a general-purpose FOSS self-control tool whose philosophy and constraints come
from a specific power-user/developer use case — not a tool for one person, and not a general
digital wellbeing app chasing competitor parity.

**Why the middle position is stated explicitly:** each collapse has a distinct failure mode.
"It's for me" overfits every abstraction to one workflow. "General wellbeing app" imports every
feature a competitor has. The use case sets the constraints; the implementation generalises them.

**Consequence:** feature proposals are judged against the boundary examples in `docs/archive/overview.md`, not
against a competitor matrix.

## D-009 — Boundaries are the product; mechanisms are implementation

*Decided: 2026-08-14.*

The app is not fundamentally an ad blocker, porn blocker, app timer or VPN. The user expresses a
boundary; the app chooses the mechanism.

**Consequence, and it's a real one:** the code has no boundary object. Domains carry four rule
modes, apps carry none, and the two live in unrelated stores. `docs/archive/approach.md` B2 exists because of this
decision, and two of the six boundaries in `docs/archive/overview.md` are currently inexpressible.

## D-010 — Least invasive mechanism wins; privacy includes not observing

*Decided: 2026-08-14.*

Privacy is not only "we don't upload data" — the app should avoid observing information it does
not need. Where two mechanisms enforce the same boundary, the one that observes less wins, even
if the other is more powerful. More privilege is not automatically better.

**Consequence:** this is a *test* proposals must pass, and the current code fails it in one place.
Whole-app blocking is enforced by the accessibility service, which reads browser address bars;
Shizuku package suspension would enforce harder while observing almost nothing (`docs/archive/approach.md` B7).
Reading address bars remains justified for section rules, where nothing cheaper can see a path.

It also settles HTTPS interception permanently: it is rejected on principle, not on feasibility.

## D-011 — Separate observation, classification, policy and enforcement

*Decided: 2026-08-14.*

Four distinct concerns, four distinct layers.

**Consequence:** `DnsVpnService.ruleBlocks()` currently mixes all four — it observes DNS packets,
evaluates schedules, accrues budgets and synthesises the block answer. `docs/archive/approach.md` B1 splits it.
This decision also means enforcement mechanisms are pluggable by design, which is what makes B7
(Shizuku) a swap rather than a rewrite.

## D-012 — Threat model is impulsive circumvention, not a determined owner

*Decided: 2026-08-14.*

Target: "I decided at 9 PM I don't want this available, and at 11:30 PM I impulsively try to undo
it." Explicitly **not**: an owner with ADB, recovery, root, factory reset and unlimited effort.

**Why it matters:** it gives a stopping rule. Friction is calibrated to the impulse, so
"make bypass harder" is not self-justifying — it has to beat the impulse threshold, and past that
it costs device ownership for nothing. Strict mode's existing 10-minute delay and 5-minute window
are a reasonable expression of this (still an unvalidated default). Device Owner is rejected under
it: it fights an adversary this project doesn't have.

## D-013 — The VPN is optional; the rest of the app survives without it

*Decided: 2026-08-14.*

Focus Fence must keep working when PCAPdroid, WireGuard, another VPN or a development experiment
holds Android's single VPN slot. The VPN must stay easy to stop.

**Consequence:** currently only half true, and this decision is what makes that a bug rather than
a limitation. Section rules and app blocking run in the accessibility service and survive; domain
schedules and budgets are evaluated inside `DnsVpnService` and stop dead. `docs/archive/approach.md` B1 and B4.

**Interaction with strict mode:** strict lock refusing `ACTION_STOP` is *not* a violation — it's
the impulse filter from D-012, and the 10-minute unlock path keeps the owner in control. The line
is friction, not prevention.

## D-014 — No premature SDK or general policy engine

*Decided: 2026-08-14.*

Longer term the policy/filtering logic should be clean enough for another developer to use or
extend. But abstractions have to prove their value in the app first.

**Consequence:** B2 designs a boundary model around the six concrete examples in `docs/archive/overview.md`, not
around a general policy language. Guards the source-model work (B6) from becoming a matcher
rewrite — audit 03 found the existing `HashSet` adequate at ~100k entries.

## D-015 — MIT license (superseded by D-038, 2026-11-25)

*Decided: 2026-08-15 by @flyboy-byte.*

MIT, over the MPL-2.0 / Apache-2.0 / GPLv3 candidates from audit 03. Rationale: it costs the
least to everyone, imposes no obligations that would complicate a future library extraction
(D-014), and matches StevenBlack/hosts — the project's main upstream data source — so there is no
mismatch between what we consume and what we publish. The reciprocity MPL or GPL would buy is
worth little here: the value of this project is the design and the maintenance, not code a
closed fork could meaningfully strip.

Apache-2.0's explicit patent grant is the one real thing MIT gives up. Accepted — there is no
patentable subject matter here and no corporate contributor to worry about.

**Consequence:** `LICENSE` at the repo root, `SPDX-License-Identifier: MIT` in the README, no
per-file headers. Unblocks W3 and therefore the first release. Needed @sidewinderzz's
acknowledgement — copyright is shared and one maintainer cannot license the other's work.

**Acknowledged 2026-08-15 by @sidewinderzz**, stated directly when asked during the session that
produced this commit. Recorded here by the agent that asked, so if a stronger artefact is wanted
before a binary ships, a signed commit or an issue comment from @sidewinderzz supersedes this
line.

## D-016 — Adult-content blocking is a category list plus SafeSearch, not a content engine

*Decided: 2026-08-15.*

Adult-content filtering is in scope as a **first-class category**, implemented with two
mechanisms and no third:

1. **Curated category lists** (HaGeZi NSFW, StevenBlack's porn extension) loaded as ordinary
   sources through the multi-source work (B6/W11). These are hosts-format files that drop
   straight into the existing matcher — architecturally this is *free*.
2. **DNS-level SafeSearch enforcement** — rewriting queries for the major search engines and
   YouTube to their safe-search hostnames, so image and video search stops surfacing the
   content that a domain list can never catch.

Explicitly **rejected**: any "deeper layer" engine — TLS/SNI inspection, full traffic routing,
on-device image or text classification, or a content-scanning proxy.

**Why the deep engine is the wrong answer here, specifically:**

- It requires seeing content. This app's privacy claim (D-010) is not "we don't upload your
  data", it is "we don't look at it in the first place". A classifier that judges whether a page
  is pornographic must first read the page. That is the single largest thing this project has
  said it will not do, and adult content is precisely the category where being watched is most
  invasive.
- It requires routing everything. The `/32`+`/128` route trick is the whole reason battery cost
  is negligible. Inspecting content means carrying real traffic, which breaks the premise the
  README sells.
- It mostly cannot work anyway. TLS hides paths and payloads; ECH is eating SNI. The realistic
  ceiling for on-device inspection in 2026 is hostname-level — which is exactly what DNS already
  gives us, for free.
- The threat model doesn't need it (D-012). The adversary is an impulse, not an adversary. A
  category list plus SafeSearch defeats the impulse; nothing defeats a determined owner, and the
  attempt costs privacy, battery and complexity.

**Where the honest gap is:** mixed-content platforms (Reddit, X, TikTok, Telegram, Discord) serve
both adult and non-adult content from the same hostnames. DNS cannot separate them, and neither
can anything else short of reading content. This is **parked, not solved** — see
[`docs/parked.md`](docs/parked.md) P-001. The app says so plainly in the UI and offers the whole
domain as an ordinary target; it does not imply a precision it doesn't have. YouTube restricted
mode is parked separately (P-002) because it may need an HTTP header a DNS filter cannot set.

**Consequence:** adult filtering ships as W14, sequenced after W11. No new architecture. The
category toggle must be protected by strict mode (D-012's friction is more load-bearing here
than anywhere else in the app).

---

## D-021 — One release signing key for every Focus Fence release

*Decided: 2026-11-23 by @flyboy-byte. Resolves O-002.*

**Numbered D-021, not D-017,** because the unmerged `shareddev` branch already uses D-017 to D-020 (allowlist,
partner-held keys). **It supersedes the 2026-08-18 O-002 resolution on `shareddev` (commit `9214641`)**, which
said @sidewinderzz would generate and hold an RSA 4096 key and sign by hand. That key was never used: every
release since 2026-11-17 has been CI-signed with the key below, so this records what actually happened and
needs @sidewinderzz's agreement, since it reverses what he was assigned.

Every release APK of this app, from any branch, is signed with the key already held in this repo's
Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, added
2026-11-17). It has signed every `v*-accountable` release since then (up to 2.10.0), and
those builds are on real phones, so it already is the app's identity: changing it now would force
every install to uninstall and lose its rules, exactly the failure O-002 warned about.

**The key, so anyone can check a release is genuine** (public values, not secrets):

| | |
|---|---|
| Certificate SHA-256 | `2ca769a523a0cf41bcba67abadc71c5abe5daddfeb130665f853c84476098671` |
| Public key SHA-256 | `deb822114c362ad960c2d8c3f42cfce9bcd1b0926625aabbaacc0cb2b60f3bb2` |
| Subject | `CN=Focus Fence Accountable, OU=flyboy-byte, O=Focus Fence, C=CA` |
| Algorithm | RSA 2048, APK Signature Scheme v2 |
| Valid | 2026-11-16 to 2054-04-03 |

Check one with `apksigner verify --print-certs <apk>`: the certificate SHA-256 must match.

**Answers to O-002's questions:**

1. *Who generated and holds it:* @flyboy-byte.
2. *Does the other maintainer hold a copy:* not as a file. @sidewinderzz, as repo admin, controls the
   secrets and the workflows that use them; that is the second point of control.
3. *Backup:* @flyboy-byte holds the original keystore file (located 2026-11-23) and a second copy recovered from
   the secrets the same day (fingerprint checked against the certificate above). Both stay out of the repo, chats and
   synced drives; location deliberately not written here. Keeping one copy offline and encrypted is the holder's job.
4. *CI or by hand:* **CI signs**, from the secrets above. The doc's hand-signing recommendation was
   not followed; the risk is contained because only `release.yml` reads the secrets and it runs on
   pushed `v*` tags only. `android.yml` runs on `pull_request` and never references them, and GitHub
   does not pass secrets to fork PRs.

**Deviations from `docs/signing-key-custody.md`, accepted:** RSA 2048 instead of 4096 (Android and
every store accept it; 2048 is still the common default), and about 27 years of validity instead of
30 or more (it outlives any plausible life of this app; Play's own floor is 2033).

**Rules that follow:**

- Any signing config (including the one proposed in #11, which reads `FOCUSFENCE_*` variables) must
  use **this** key. A second key for the same application id is never acceptable.
- Never add these secrets to a workflow that runs on `pull_request`, and never print them.
- A build without the secrets (forks, local) stays unsigned or debug-signed, never a "release".
- Debug and CI artifacts are signed with debug keys and do not install over a release; that is
  expected, not a bug.

**What would reopen it:** the key leaking (then: new application id, announce, reissue) or being lost
(then: same, since there is no recovery). Moving to hand signing later keeps the same key and does not
reopen this.

---

## ~~D-022 — `main` is the only long-lived branch; short task branches merge by PR~~ — how work lands superseded by D-043 (2026-11-27)

*Decided: 2026-11-23 by @flyboy-byte, with @sidewinderzz. Supersedes D-005. (D-021 is the signing key, PR #15.)*

D-005's `shareddev` gate was never used as designed: work sat on `shareddev`/`logandev` from 2026-08-18
and never reached `main`, while the accountability work went from its own branch straight to `main`
in #12. Both of us now work through Claude sessions that open PRs, so the gate adds a second place for
work to strand without adding review. The shape that matches how we actually work:

- **`main` is the only long-lived branch**, the default branch, and is changed by PR. Nothing about a PR is enforced on
  the other person: PRs carry a little awareness for them instead (AGENTS.md).
- **One short branch per task**, from fresh `main`, opened as a draft PR early so the other person (and
  their Claude) can see the area is claimed. Merge within a day or two; head branches are deleted on merge.
- **Releases are tags on `main`**, and the version is bumped only in the release PR, so two builds never
  share a version (two different builds were both called 2.10.0 on 2026-11-23).
- Details, hot files and the cleanup that went with this: [`docs/archive/collaboration.md`](docs/archive/collaboration.md).

**What would reopen it:** a third regular contributor, or a release cadence that needs a stabilisation
branch.

---

## D-023 — A server operator cannot read a user's activity

*Decided: 2026-11-23 by @flyboy-byte. Replaces the "server-readable records" privacy tier.*

Anyone a server is shared with is an independent user: nothing links two people unless they choose to (an invite,
an app pairing, a group with fingerprint approval). The one place an operator could still read someone's history
was the email/web partner path, where the phone uploaded its raw activity log and the server built the report. So:

- **The phone never uploads activity records.** For an email/web partner it builds the same `Digest` the partner app
  gets, seals it with AES-256-GCM under a per-phone report key (`dns/ReportSeal`), and uploads the ciphertext hourly.
- **The key never reaches the server.** It travels to partners after the `#` of the invite link (or a resent key
  link), which browsers never send. The report page decrypts it in the partner's browser with WebCrypto
  (`server/src/main/resources/static/report.js`) and merges the hourly slices.
- **Alerts are the phone's alert lines only** (`Digest.alertText`: "Filter turned off", never a site). Weekly emails
  are a link, not content. Silence detection still uses check-ins.
- **Older apps** that still upload batches: the server checks them for alerts in memory and never stores them.
  Readable records left by earlier versions are deleted at startup.

**What the operator still sees:** partner emails (and phones, for SMS), alert texts, check-in and upload times and
sizes. **What this does not stop:** an operator who changes the server to serve a key-stealing page. It stops reading
stored history, not an attack on one's own users; running your own server is the answer to that, and the server code
stays in this repo for exactly that reason.

**Costs accepted:** the report page needs a script (only on `/p/`, `/join`, `/key`, only our own file); a partner on a
new browser needs the link again; the server can no longer cross-check record gaps itself (the phone's digest reports
missing records).

**What would reopen it:** a need for server-side analysis of activity, which this rules out by design.

---

## D-024 — Block feedback: triaged notifications, never a browser block page

*Decided: 2026-11-23. Notification as the default is @sidewinderzz's call in #14; the triage is
@flyboy-byte's proposal on #13, adopted as the direction (his agreement to the triage itself: confirm on that thread).*

A blocked site still gets a `0.0.0.0` answer (D-003), and the browser still shows its own error. Telling a block apart
from bad internet is the app's job, not the browser's: **no CA, no interstitial page** (parked as P-006).

**How the app tells you (from #13/#14):** "When a site is blocked" offers **notification** (default), the **full
"Blocked by Focus Fence" screen**, or **off**. Either is shown only after the accessibility service confirms the browser's
address bar is on the blocked site, so prefetch and other apps' background lookups never trigger it. Without that
service: a quiet notification, at most once per site every 5 minutes.

**What qualifies, by triage** (built 2026-11-24, `dns/BlockTriage`; numbers from one phone, 9,369 blocks in 5 days, 90% trackers):

| Tier | What | What happens |
|---|---|---|
| Silent | ads, trackers/telemetry, DoH bypass guards, non-front-door hosts, screen off | logged only; counts in the report |
| Notice | a user rule, or a high-risk category (adult, gambling, scam/phishing), on a front-door host the address bar confirms | the chosen style: notification or full screen |
| Partner | repeated Notice-level hits (e.g. 3 high-risk in 10 minutes) | a partner alert, like the screenshot `FlagPolicy` |

Rules that go with it: notification text for a category block stays generic ("Blocked: adult content"), so a site name
doesn't sit in the notification shade; within the "security" list, scam/phishing ranks above trackers; each tier's
action (notify me / tell my partner / just log) is a setting, with these defaults.

**As built (2026-11-24):** high-risk = adult, gambling, scam (only the lists the owner turned on). A list block's
"front door" is shape-based (bare name or www./m./mobile.), since lists carry no rule domain. The Partner tier counts only
address-bar-confirmed hits, so it needs the accessibility service: without it the owner still gets the notification, but
partners are never told (a wrong partner alert is worse than a missed one). It fires once per category, then stays quiet
for an hour. Settings → Filtering: "Also adult, gambling and scam sites" and "Tell partners if I keep trying" (on by
default; turning the latter off is behind the `QUIET_BLOCK_ALERTS` friction guard).

**What would reopen it:** a way to show a block page in the browser without a certificate authority (see P-006).

---

# Open — decided before the first release

## ~~O-002 — Signing key custody~~ — resolved by D-021 (2026-11-23)

## O-003 — Whether an allowlist overrides user rules

Scoped in `docs/plans/00-roadmap.md` Tier 1. The conservative answer is that an allowlist should
override only list-sourced blocks, never a rule the user deliberately set — so it can't silently
defeat a boundary someone chose. Not yet decided.

## D-025 — Screenshots to partners: owner-sent and blurred now, automatic later

**Date:** 2026-11-23 · **By:** @flyboy-byte · **Status:** accepted

Level B ships: the owner picks a flagged screenshot on Review and sends it. It is always the `ShotBlur` thumbnail
(24 px long edge, blurred; 48 px since the amendment below), never the clear image, even by the owner's choice, because a partner must never hold a
clear explicit image (roadmap Phase 2) and an owner in a bad moment is exactly when that rule matters. It is sealed
with the report key (D-023), so the server stores ciphertext only. Level C (automatic sending of the same thumbnail)
is the eventual step, gated on the false-flag rate and the conditions in `docs/archive/roadmap.md` Phase 2. Level D (a
clear image) stays ruled out.

**Amended 2026-11-24 by @flyboy-byte:** the thumbnail goes to 48 px on the long edge with one blur instead of 24 px
with two. At 24 px a partner saw colours only and couldn't judge whether a flag was real. Compared side by side on a
real photo: 48 px shows the shape of the scene with no detail; 96 px unblurred was rejected as close to a clear image.
The rule itself is unchanged.

**Amended 2026-12-01 by @flyboy-byte (plan 20):** the one blur is dropped; the thumbnail stays at 48 px. On a wrong
flag the blurred 48 px copy showed colour blobs, too little to tell a wrong flag from a real one. Compared side by
side: 48 px unblurred shows the shapes of people and the setting without faces or body detail; 64 px (blurred or not)
was kept on file; 96 px stays rejected. The size ceiling (`ShotBlur.MAX_EDGE`, `report.js` `SHOT_MAX`) is unchanged.

## D-026 — A partner holds one link: the invite link is their report link for good

**Date:** 2026-11-24 · **By:** @flyboy-byte · **Status:** accepted

Before this, the report key reached a partner's browser only by opening the invite (or a "key link") in that
browser, so opening an alert email in a different browser showed "the key is missing". The maintainer asked that any browser can open it. Now each invite has a long secret (`/i/{secret}`, besides the short typed code). Opened before
joining it is the join form; after joining and confirming the address it redirects to the partner's report, and the
`#k=` key rides along, so the one link works in any browser, any time. Removing the partner kills it. Unconfirmed
partners get a "confirm your email first" page and no report token (the double opt-in rule stands).

Alert emails keep a clickable `/p/{token}` link but can't carry the key (D-023), so they say to open the partner's
own link if the key is missing. Option B, a partner password that unlocks the key from any email link without the
server ever seeing it, is scoped in `docs/plans/09-partner-login.md` and not built. Dropping end-to-end encryption to
make email links work was considered and rejected.

## D-027 — The repo moves to @flyboy-byte and goes public as is

**Date:** 2026-11-24 · **By:** @flyboy-byte · **Status:** accepted

@sidewinderzz transferred the repo to @flyboy-byte (`flyboy-byte/focusfence`; GitHub redirects the old URL). It goes
public with its history unchanged. The current files were cleaned first (#40–#44); old commits still show the server
details and an early personal author address, rated low risk in `docs/public-release.md`. A rewritten history was built
and verified but not used: the maintainer wanted a clean public repo, and what visitors see is clean, while a rewrite would
change every commit hash, break changelog links and clones, and still need GitHub Support to purge PR refs. The
encrypted keystore-recovery artifact was deleted first, so it never became public. Public also means GitHub Actions
runs free.

## D-028 — Device owner (managed mode) removed; uninstall protection stays

**Date:** 2026-11-24 · **By:** @flyboy-byte · **Status:** accepted

Managed mode (Private DNS strategy switch, always-on VPN, settings lock, app suspension, network logging) needed adb
and a phone with every account removed. Judged unrealistic for real users. It was never set up on a real
phone. Removed from the app, Settings, Home and the Guide; `docs/specs/device-owner.md` is kept as history.
Uninstall protection (device admin with no policies, Ever Accountable's model) stays, now on its own small screen
with Turn on / Turn off (the latter behind the `REMOVE_PROTECTION` friction guard). A phone provisioned by an older
version gets one button that clears every policy those versions could set and leaves device ownership.

## D-029 — The app updates itself from GitHub: notify, one tap

**Date:** 2026-11-24 · **By:** @flyboy-byte · **Status:** accepted

The app isn't in a store, so without this nobody updates. Once a day (WorkManager, `update/Updates`) it asks GitHub for
the latest release; a newer full release shows one notification per version and a banner on Home ("X is available ·
What's new · Update · ✕", after @sidewinderzz's Tokalot). Nothing downloads until the owner taps; the APK must come
from this repo's release downloads, be this app, be newer, and carry the installed copy's signing certificate, and
Android's installer still confirms. On by default with a Settings switch, because it is the one request the app makes
that the owner didn't set up (GitHub sees the phone's IP). Considered: fully automatic where Android allows (rejected:
The maintainer chose notify-and-tap); off by default (rejected: people would stay on old versions). If the app ever goes to
F-Droid, this must be off in that build.

**Amended 2026-11-25:** the once-a-day background check missed 2.16 for hours; the maintainer had to check by hand in
Settings. Now it works like Tokalot's: a check when the app opens and when the screen comes on, at most every 3 hours
(30 minutes after a failure), with WorkManager every 6 hours as a backstop. Still one notification per version and
the Home banner; nothing downloads without a tap.

Amended 2026-11-25: every launch checks, then at most every 20 minutes (maintainer's call). He opened 2.17 an hour after
2.18 shipped and got nothing, because the last check was under 3 hours old.

**Amended 2026-12-14:** automatic checks are off until the owner turns them on, with a sentence first saying the
download comes from GitHub and skips any store's checks. Installs that used to check are asked once. Updates is the
first group in Settings. Reason: F-Droid's opt-in rule (docs/plans/11-fdroid.md). With checks on, ignoring the banner for
three versions slows checks to once a day; a fourth turns them off and says so. Updating starts the count again.

## D-030 — No downgrades in the app; a bad release is fixed by rolling forward

**Date:** 2026-11-24 · **By:** @flyboy-byte · **Status:** accepted

Android refuses to install a lower version over a higher one; the only on-phone route is uninstalling, which wipes
rules, strict mode and partner links and tells partners the app was removed. So there is no "revert to an older
version" in the app. A bad release is undone with a new one (2.x.1) that reverts the change: every changelog line names
the commit to `git revert`, and the update banner delivers it within a day. Settings → About links to the GitHub repo,
where every release stays available. A settings backup/restore was offered and declined for now.

## D-031 — Release notes carry "What's new"; the privacy pages live on GitHub Pages

**Date:** 2026-11-24 · **By:** @flyboy-byte · **Status:** accepted

The release workflow writes a `## What's new` section from `tools/changelog.py notes <previous tag>`; the app reads it
for the update banner, the Update screen and Settings → About → What's new (`UpdateCheck.userNotes` drops commit and PR
references, scope prefixes and the Docs/Maintenance/Tests sections). Releases 2.11 to 2.14 were backfilled. The About,
Privacy, Limits and self-hosting pages (`docs/site`) publish to https://flyboy-byte.github.io/focusfence/
(`.github/workflows/pages.yml`); the server no longer serves them at all (maintainer's call: delete, no redirect), so apps up to
2.14 get a not-found page from that button until they update.

## D-032 — UI direction: plain in a good way, colour only for state, ordered by rank

**Date:** 2026-11-24 · **By:** @flyboy-byte · **Status:** accepted

From the maintainer's reactions to a mockup and to 2.14: plain, not generic AI. Rules for every screen:
- Colour carries state only, and it comes from the theme: primary = working, tertiary = needs you, error = off or
  broken (`ui/StatusColors`). Revised 2026-11-24: the first version used fixed greens and ambers harmonized with the
  palette, but the maintainer wants the system theming followed (one fixed green doesn't suit every theme). Green stays as
  the fallback theme where Material You isn't available. The icon shape carries the meaning in every palette.
- One strong element per screen (Home's status card, Screen checks' Review button); the rest is plain lists with
  dividers, sentence-case headings, short copy. No dashboard tiles, icon circles or uppercase micro-labels.
- Each screen is ordered by rank: what matters and gets used most first, rare and technical last or folded under
  Advanced. Settings: Protection, Blocking, Advanced, About. Partners: partners first, the server connection last once
  set up (first until then).
- Never show the AI's label unless something was flagged.


## D-033 — Server delivery: Docker for others, a systemd tarball for hosts without Docker; dns-filter retired

**Date:** 2026-11-24 · **By:** @flyboy-byte (asked Claude to decide) · **Status:** accepted

- Each `server-vX.Y.Z` tag publishes two things from one build: a container image (Docker Compose, with optional Caddy
  for HTTPS) and a tarball with `install.sh` (systemd, health check, automatic rollback). Compose is the default in
  the README; the tarball is for hosts that don't run Docker.
- The maintainer's VPS runs the tarball path (`FF_SERVICE=ffbackend sudo ./install.sh`), not Docker: the box hosts several
  other apps under systemd and nginx, and running the released tarball tests the same path self-hosters get. It
  replaces the old "rsync a local build" deploy.
- Server releases are never GitHub's "Latest" (`--latest=false`), and the app ignores non-app tags, because the app's
  self-update reads `releases/latest`.
- The separate `dns-filter` stack (AdGuard Home over DNS-over-TLS, invite page) is retired rather than merged: the FF
  server never becomes a DNS resolver for phones, because it would then see every lookup (against D-023), add a round
  trip to every lookup and become a single point of failure for browsing. Retirement waits until the last person on it
  has moved to the app.

## D-034 — Rounded groups, Settings reordered, block notices simplified, Block history

**Date:** 2026-11-25 · **By:** @flyboy-byte · **Status:** accepted (from a canvas mock he approved)

- Blocking and Settings use rounded groups like Android's own Settings (`ui/Tiles`: rows as tiles on the
  surface-container colour, 24dp ends, 6dp joins), so they match the rounded cards elsewhere. D-032's rules stand.
- Settings order: Protection (strict mode, uninstall protection, accessibility service), Blocking, Updates, About,
  Advanced. Partners, Screen checks, Categories and Set up only show in the classic layout (they are tabs otherwise).
- "When a site is blocked" is its own screen. A blocked site always fails silently (it just doesn't load); the one
  choice is whether a notification comes too ("Notify me"). The full-screen option is gone; a saved "screen" choice
  reads as notification.
- New **Block history** page, behind an obvious full-width button on the Blocking tab and the notice screen. Two
  tabs, the D-024 triage made visible: **Sites** (your rules and front doors of content/threat lists, by day, one
  visit = one entry) and **Trackers and ads** (everything else, counted per company domain). From the phone's own
  log (`dns/BlockHistory`); stays on the phone.
- Uninstall protection copy made honest: Android offers "Deactivate & uninstall" in one step, so it is one extra
  confirm, not a lock. So the moment Android asks to turn it off, the phone pushes that alert to the server at once
  (`SyncWorker.pushAlertsNow`, under goAsync) instead of waiting for the next sync: partners hear "Uninstall
  protection is being turned off. Focus Fence may be uninstalled next" within seconds. Offline, the "phone went
  silent" alert is still the backstop. No dead man's switch beyond that.

## D-035 — One invite, every phone enrolled, the server knows who watches whom; admin sign-in is one factor

**Date:** 2026-11-25. **Status:** built, 🧪 until seen on two phones.

**Why.** Adding a second phone took five separate paths with their own rules (enrollment code, email invite, pairing
key plus typing the server address, group invite, admin sign-in), and the watching phone left no trace on the server, so
nobody could tell whether it had worked. The maintainer asked to simplify server accounts, keep all three
partner kinds, and not worry about breaking existing users.

**Decided.**
- One partner invite. In a browser it's the email partner; pasted into the app it enrolls that phone (the invite is its
  credential) and pairs it. The "Pair with a partner's app" button and typing a pairing key are gone.
- Every phone on the server is enrolled. Only an enrolled phone opens a new mailbox, which closes the anonymous path.
- The server records app partners (`Device.appPartners`) and the admin page shows them. The maintainer chose this over keeping
  the pairing blind: he runs the server and is its only user. Report contents stay sealed (D-023).
- Groups stay. A group invite carries an enroll-only server invite, so members enroll too.
- *Join with an invite* takes any invite, including the admin page's People message. Server → Save connects at once
  and says whether it worked.
- Admin sign-in is an emailed code **or** an authenticator code, not both (the maintainer, same day). The authenticator is
  optional and set up from Activity; recovery codes work in its place.

**Not kept.** Pairings and invites made before this: old app versions can't open new mailboxes, and old pairing-key
messages aren't accepted by Join.


## D-036 — The dead man's switch: one hour of silence, every partner told, and told when it's back

**Date:** 2026-11-25 · **By:** @flyboy-byte · **Status:** accepted

The phone already checks in with every sync (WorkManager, about 15 min). The 2026-11-25 export measured it: no gap over
21 minutes in any state, all night (on the charger; 115 screen-off gaps, median 15 min). So the server's silence window
drops from 4 h to 60 min (`FF_STALE_MINUTES`, four missed check-ins). Uninstall protection keeps its instant alert at
"Deactivate" (#76); the silence alert covers what that can't see: a wipe, a USB uninstall, a force-stopped app, a
phone switched off.

Three changes with it:
- **App partners hear it too.** Before, only email partners got "phone went silent"; an app partner's phone noticed
  after 14 h of mailbox silence. The server now keeps what partners were told (alert lines, 100 / 14 days) and app
  partners read it from `/p/{token}/alerts` each sync, so they get the same alerts as email partners within about
  15 min. Their mailbox alerts are skipped when the feed answers, so nothing arrives twice.
- **"Checking in again."** When a silent phone checks in, partners are told, so a dead battery doesn't leave an alarm
  hanging.
- Alert text is the same as email already carries (D-023): no sites, no activity.

**Not yet known:** an unplugged night. If deep Doze stretches check-ins, the window gets longer at night rather than
everywhere.

**Amended 2026-11-25 by @flyboy-byte, as an experiment (maintainer's call): no internet is explained, not excused.** A dead zone still sets off the silence
alert after 60 minutes (the server can't tell it from protection being off), and the alert now says partners will be
told what happened if the phone reconnects. On the first check-in after a gap of 30+ minutes the phone sends its own
account of the gap (`dns/GapAccount`, signed separately as `gap|…`): whether it had internet (diag `net` samples),
whether it restarted, whether the filter was off and for how long, and missing log records. The "checking in again"
message carries it: "…after 2 h 3 min without a check-in. While it was quiet: the phone had no internet; protection
stayed on the whole time." A bad signature drops the account, never the check-in. A "heads-up before going offline"
that would hold the alert was offered and declined: it would give anyone a way to buy quiet time.
To drop the experiment: stop sending `gap` in `SyncWorker.heartbeat`; the server already treats it as optional.

## D-037 — Flagged screenshots go to partners automatically, after a delay, uncapped

**Date:** 2026-11-25 · **By:** @flyboy-byte · **Status:** accepted, built on branch `silence-alerts` (not released)

Level C of roadmap Phase 2, chosen by the maintainer: a flagged screenshot is sent to partners automatically after a short delay.
The owner gets a notification when it's flagged and can add a note before it goes, but can't stop it. **No daily cap**
(maintainer's call), which overrides gate (3) in the roadmap. Unchanged: it is always the 48 px blurred thumbnail
(D-025), never a clear image; sealed with the report key; labelled "sent automatically" for the partner.

Known risk, stated so it isn't rediscovered: the AI's flags are mostly wrong today (all 7 reviews in the 2026-11-25
export were "wrong", the same pattern as 7 of 8 before), so most automatic sends will be innocent screens. The blur is
what makes that acceptable. Order agreed: silence alerts first, then the report page, then this.

How it works: a shot `FlagPolicy` flags (the partner-level bar, not the owner's lower review bar) is turned into the
`ShotBlur` thumbnail at once and queued (`ShareQueue.enqueue(auto = true)`, `dns/AutoShare.DELAY_MS` = 10 min). The
owner gets a notification with that exact picture and an inline "Add a note" reply (`monitor/AutoShareNotice`); there
is no cancel. A one-off WorkManager run at the send time uploads it as a sealed report slice; only then is
`svc partner shot_auto_sent` logged, so the partner's alert ("A screenshot was flagged and sent to you blurred") never
arrives before the picture. The report labels it "Sent automatically". Needs a server connection (an enrolled phone);
without one nothing is queued.

## D-038 — AGPL-3.0, so the app can ship NudeNet as the screenshot check

**Date:** 2026-11-25 · **By:** @flyboy-byte, with @sidewinderzz's agreement · **Status:** accepted

The GantMan model calls ordinary pictures "porn" (close-up faces, bare skin, textured surfaces), and in early use
its partner-level flags were often wrong. NudeNet detects exposed body parts instead of judging the whole picture and
found none on those false alarms. It was preferred on accuracy, licences aside (Marqo, Apache-2.0, was also tried).
NudeNet's repo and the YOLOv8 it builds on are AGPL-3.0 (its PyPI page says MIT; treated as AGPL), so the
project moves from MIT to AGPL-3.0. Copyright holders @flyboy-byte and @sidewinderzz agreed (2026-11-25).

What changes: anyone distributing the app, modified or not, must offer its source under AGPL; nobody can ship a
closed-source version with NudeNet inside. The server doesn't run the model and is unaffected in practice. Releases
up to 2.21.0 stay MIT. Not tested: either model on real explicit content (we don't fetch any to test with); the
measure is the owner's review answers after release.

How it's wired (2.22.0): a capture whose risky score is at least the owner's threshold or 0.50 runs NudeNet
(`monitor/NudeDetector`, 320x320, ~6 MB float16). A partner flag needs an exposed breast, genitals, buttocks or anus at
0.40 or more (`dns/BodyCheck`); that replaces `FlagPolicy`'s persistence and corroboration rules, which stay as the
fallback if NudeNet can't load. A confirmed body part flags even when the first model scored it between 0.50 and the
owner's threshold, since the first model under-scores real nudity as often as it over-scores faces. Converted model
checked against the ONNX original on the five screenshots: max difference 0.0008; ops all v1 plus DEQUANTIZE v3.

**Amended 2026-11-25 by @flyboy-byte: suggestive is captured, report-only.** 2.22 threw away NudeNet's covered-part
classes, so lingerie and swimwear were ruled out with the faces. Now a risky picture (first model ≥ 0.50, `sexy` counts)
whose body check finds a covered breast, buttocks or genitals at ≥ 0.45 is "suggestive" (`BodyCheck.classify`):
on the owner's review card ("body check: suggestive (…)") and a line in the partner report ("Suggestive image (lingerie
or swimwear) in Instagram", `svc monitor suggestive`, never urgent). No alert, no picture, for its first week; then the
owner's review answers decide whether it alerts or sends like nudity. Both models must agree because each alone
mistakes ordinary things (faces; T-shirts).

## D-039 — Block lists made plain; updates happen in the Home banner

**Date:** 2026-11-25 · **By:** @flyboy-byte · **Status:** accepted

The maintainer: the Categories screen needed a rework to be easier to use, and the update
screen should show the download size and work like a single header with everything in it. Block lists now
shows every list's Off / Report / Block as three buttons in two rounded groups (Protection, Content), with plain names
("Ways around the filter", strength Light / Standard / Strong / Strongest) and Always allow as its own group. Lists were
never refreshed unless the owner pressed "Update list" on each card; `data/ListRefresh` now refreshes on-lists older than
7 days once a day on Wi-Fi and fetches a missing one on any network, and one "Update now" remains. The update banner
shows the size and does the download, checks and hand-off itself (`update/Installer`); the notification and Check now
open Home. The strict-mode guard on loosening a list or removing an allowed site is unchanged. Not yet seen on a phone.

**Amended 2026-11-25 by @flyboy-byte: the lists are extra blocking on top of the app's purpose.** The maintainer: their purpose
is general blocking on top of porn accountability, and should be treated that way. So the
screen has two groups: "Accountability · always on" (Adult, and Ways around the filter, which protects it) and "Extra
blocking" (ads/trackers/malware with its strength, malware & phishing, scams, gambling, social, piracy). A core list
(`Bundle.core`) offers Report or Block only; one stored as Off by an older version counts as Report
(`Categories.effectivePolicy`), so the adult list is never silently off. Moving it from Block to Report is still guarded.

## D-040 — Servers: self-host or be invited; Resend or SMTP; server releases kept current

**Date:** 2026-11-25 · **By:** @flyboy-byte · **Status:** accepted

Plan 10, journey 2. A new person gets a server by running their own or being invited onto someone's (the People
message); there is no public sign-up server, and ff.flyboybyte.com stays private. Email goes through Resend when a key
is set, otherwise plain SMTP (`FF_SMTP_*`, angus-mail), otherwise the log; the maintainer's call. The newest server release was 1.0.1, from before D-035, so a self-hoster couldn't run today's app against it;
server releases are now kept current with the app (AGENTS.md → Releases), starting with server-v1.1.0. The self-host
path now ends with the phone connected: the installer's last step and `admin codes add` print the two lines to paste
into the app.

## D-041 — App and server support each other two protocol levels back, held by CI

**Date:** 2026-11-25 · **By:** @flyboy-byte · **Status:** accepted

The maintainer's call. `dns/Protocol` (compiled by both) holds `LEVEL`, raised only when a request or response one side
depends on changes shape, and `WINDOW` = 2: each side keeps working with the other's last two levels. The server sends
its level and oldest supported app level on every response (`X-FF-Server-Protocol`, `X-FF-Server-Oldest`) and at
`/v1/version`; the app sends `X-FF-Protocol`, remembers its own server's levels, and the Partners screen says which side
to update when they're out of range. Out of range warns and keeps trying (the maintainer's choice); the filter is never affected.

CI: `server/src/test/.../compat/CompatLevel<N>Test` replays every call level N's app makes, with literal JSON and
signature formats, against the current server; `CompatWindowTest` fails if a level in the window has no suite. App
releases run `tools/check_protocol.py`, which fails if the newest `server-v*` release can't serve the app. A server
release from before this speaks level 1.

Also 2026-11-25: Settings → Feedback & bug reports opens one of three GitHub issue forms (bug, feature request, feedback; the maintainer's call) (`.github/ISSUE_TEMPLATE/bug_report.yml`) filled with
versions and, if ticked, a numbers-only summary the owner sees first (`dns/BugReport`). The repo is public, so the app
and the form both say not to paste logs or screenshots, and the app sends nothing itself.


## D-042 — One kind of partner, and a clean protocol cut (plan 13)

**Date:** 2026-11-26 · **By:** @flyboy-byte · **Status:** accepted (built; not yet released)

The maintainer, after testing 2.26 on two phones, found email and app partners tangled together with a poor UI: no
pasting, one clean setup, and the old paths removed completely. Production was paused and the live server wiped the same night.

One kind of partner: a person with devices (their Focus Fence app, or a browser). Email versus app only decides how
alerts reach them. Invites are an 8-character code, its QR code (the code's `/c/` link), or an email with a link of its
own (`/j/`); single use, 24 hours. **No approval step** (maintainer's call):
whoever uses an invite first joins. Each device makes its own P-256 key pair; the owner's phone seals the report key to
it (ECIES with its own label) at its next check-in, so no key is ever in a link or seen by the server. A device added
later with the report link alone is never silent: the owner's phone notifies, the partner is emailed, other partners get
a housekeeping alert. The cost, accepted: a server operator could join a pending invite, or add a device using a report
token it stores in the clear; both show up as a named partner or device on the owner's phone. (Since 2026-12-15 a key
swapped under a known device's id is refused too: `dns/SealPins`.)

Removing a partner, a partner leaving, or a partner dropping a device makes the owner's phone start a new report key.
Ask-a-partner replaces the read-aloud unlock codes (maintainer's call); a handed-over partner PIN still works offline.

Clean cut: protocol level 2 with `Protocol.FLOOR = 2`, so level-1 apps get HTTP 426 and the server and app delete old
partner data (pairings, watches, mailboxes, groups, app partners, email double opt-in, SMS, the screenshot blob store)
instead of converting it. Groups and SMS remain ideas in scope notes only. App 3.0.0 and server 2.0.0 ship together.

## D-043 — Ordinary changes go straight to `main`; pull requests for what is hard to undo

**Date:** 2026-11-27 · **By:** @flyboy-byte · **Status:** accepted. Supersedes how work lands in D-022.

D-022 was shaped for two maintainers watching each other's pull requests. There is now one active maintainer, so a PR
for every change added a wait and a merge step without adding a reviewer. Users and self-hosters only receive tagged
releases, and the release build runs the app tests, so a bad commit on `main` reaches nobody until it is released.

- `main` stays the only long-lived branch. Releases stay tags on it, made only when the maintainer asks.
- Docs, fixes, tuning, UI, logging and tests are pushed straight to `main` after `tools/check.sh` passes.
- Pull requests remain for the server, the protocol, partner encryption and data, the updater, signing, CI and release
  workflows, big or uncertain changes, and everyone else's contributions.
- CI runs once per change: on pushes to `main` and on pull requests.

**Cost accepted:** `main` can be red until the next fix, and nobody looks before a direct push.

**What would reopen it:** a second regular contributor, or a bad release that a review would have caught.


## D-044 — Covered parts alone are a report line, not a flag; flags are named by what the body check found

**Date:** 2026-11-30 · **By:** @flyboy-byte · **Status:** accepted, released in 3.2.0; first point amended the same day (below). Amends D-038.

The body detector reports covered intimate parts on ordinary clothing, so letting them flag on their own (with a high
first-model score) could send partners
pictures with nothing in them, labelled with the first model's word.

- "Suggestive" is a line in the partner report, with no alert and no picture, unless alert-level words were on screen in
  that app in the last 3 minutes (the context rule is unchanged).
- Nudity found by the body check is still a flag anywhere.
- A flag is named by the body check's finding ("suggestive", or the exposed part), not by the first model's label.
- The Flag sensitivity setting only controlled the removed rule, so it is gone. Everyone has the old default where the
  first model still decides alone (no body check available).
- The owner's review list holds flags and body-check matches, not everything the first model scored high, and says which
  were queued for partners.

**Cost accepted:** a suggestive picture with no explicit words before it no longer reaches partners as a picture.

**What would reopen it:** real misses of that kind, or a detector that tells clothing from lingerie.

**Amended 2026-11-30 by @flyboy-byte: the first point went too far; fewer false flags must come from better checks.**
- Covered parts on a picture judged 0.50 or more (`FlagPolicy.SUGGESTIVE_FLAG`, the old default sensitivity) can flag
  again, labelled "suggestive". Below that, without explicit words just before, they stay a report line.
- A second look: nudity under 0.60 (`FlagPolicy.SURE`) and suggestive matches are held, the same app is captured again
  4 s later (models always run, even on an unchanged screen), and only a finding there too makes a flag (`why=repeat`).
  Nudity at 0.60 or more, and anything right after explicit words, flags at once as before.
- Why: a finding in a single frame of moving picture is often a misread, and the next capture finds nothing. A picture
  someone is actually looking at is still there.
- The other points stand: no sensitivity setting, flags named by the body check's finding, the review list as above.

**Cost accepted:** a weak match seen for under ~4 s doesn't reach partners (it stays on the owner's review list and in
the report line).


## D-045 — Screen-check models: ship the two we have; a new one starts record-only

**Date:** 2026-11-30 · **By:** @flyboy-byte (asked for one recommendation after a full audit) · **Status:** accepted.

- The next release bundles the same two models as 3.2.0: GantMan MobileNet v2 and NudeNet 320n.
- A candidate model ships first in **record-only** mode: scored and logged, changing nothing. It may only remove or add
  flags after real use shows what it would have done to pictures the owner marked as real.
- Detection changes are judged on the public-photo bench (`tools/bench/`) under a rule fixed in advance: fewer false
  flags **and** at least 95% of known catches kept. Nothing explicit is downloaded for it.
- The covered-part bar stays at 0.45. The same-day change to 0.55 traded catches for quiet and is undone.

**Why:** every second model that cut false flags a lot also lost known catches. What any of them loses on explicit
pictures can't be measured without such pictures, none has run on a phone, and they are 2-15x today's size. Evidence:
[`docs/models.md`](docs/models.md).

**Cost accepted:** false flags stay at today's level on still pictures until a record-only model proves itself.

**What would reopen it:** a candidate that passes the bench rule and, in record-only use, would have dropped no picture
the owner marked as real.


## D-046 — In AI chat apps, a quitting or detection word anywhere on the screen cancels a word alert

**Date:** 2026-12-05 · **By:** @flyboy-byte · **Status:** accepted, released in 3.6.1. Narrows plan 17's word alerts.

- In AI chat apps (`RiskTerms.AI_CHAT_APPS`: Claude, ChatGPT, Gemini, Copilot, Perplexity, Grok, DeepSeek) a word such
  as "recovery", "classifier", "NudeNet" or "Focus Fence" anywhere on the screen stops a word alert. Elsewhere it still
  has to be within 40 words of the explicit word.
- The words are still recorded in the sealed report, and screenshots are still checked.
- Considered and not chosen: no word alerts at all in AI apps (a request for explicit writing would go unnoticed).

**Why:** a chat about building or using a filter names explicit words and detection words hundreds of words apart, so
the 40-word reach misses it and partners would be alerted.

**Cost accepted:** an explicit chat in an AI app that also mentions recovery or detection anywhere on the screen
doesn't alert.

**What would reopen it:** a real explicit AI chat that stayed quiet because of this.

## D-047 — Partners reply with fixed words the server reads and a note it can't

**Date:** 2026-12-07 · **By:** @flyboy-byte · **Status:** accepted, built on `report-redo` (PR #212), not released. Plan 22 step 3, plan 23.

- A partner answers an alert line, a goal (Cheer) or the report with one of five fixed replies and an optional note.
- The fixed reply and the partner's name are server-readable, so the server can word the owner's notice; the note is
  sealed in the partner's browser with the report key under its own label (`ff-reply|<deviceId>`), so a note can never
  pass for a report slice. The phone tries the current and the previous report key.
- Replies are owner notices of kind `reply`, sent only to apps that ask for them (older apps would read one as "a
  partner left"); 30 per partner a day.
- Goal streak milestones are partner alerts without the goal's text, once per run.
- Considered and not chosen: free text only (the server couldn't word a notice, and every reply would need the key);
  buttons only (no room for a personal word).

**Why:** the maintainer's pick (buttons + private note); it keeps the server-readable part to words partners chose
from a fixed list.

**Cost accepted:** the server learns that a partner replied, which reply, and to which alert time or goal id.

**What would reopen it:** a reason the reply kind itself is too revealing.

## D-048 — A new app ID, `com.flyboybyte.focusfence`, from 4.0.0

**Date:** 2026-12-09 · **By:** @flyboy-byte · **Status:** accepted, on `main`, not released. Plan 11 D1 = (b).

- The app ID changes from `app.focusfence.accountable` to `com.flyboybyte.focusfence`, the maintainer's own domain
  reversed. F-Droid reads an ID as a domain, and `focusfence.app` belongs to someone unknown.
- Fresh start: nothing moves from the old app. The new app is a new install and a new device to the server (the device
  key can't leave the phone's keystore), so it enrolls again and partners join again. The old app's updater can't
  install it (package check), so 3.8.0 users install 4.0.0 by hand and remove the old app.
- Server 2.7.2's invite page opens the new ID by default (`FF_ANDROID_PACKAGE` still overrides it).
- The name people see drops "AC": **Focus Fence** (Claude's pick, which the maintainer asked for).
- Namespace (`app.focusfence`), tags (`vX.Y.Z-accountable`) and the signing key stay as they are.
- Considered and not chosen: carrying settings over with a same-key transfer, or a server-side "moved to" handoff.
  The maintainer is the only user, so neither was worth the work.

**Why:** the ID could only get harder to change, and F-Droid needs it.

**Cost accepted:** anyone on 3.8.0 reinstalls and sets up again; partners see the old phone go quiet or be removed.

## D-049 — 4.1.0: goal days, uninstall protection as a status row, themes, renaming

- **Goal days are three states** (done, missed, blank) and any of the last 7 days (today and 6 back) can be set. A blank
  day still inside that window neither counts nor breaks a streak; once older it breaks the run like a missed one. For a
  weekly goal a short week breaks the run only once its last day is out of the window. Partners see the same week view
  (report page, week arrows, red days in the report's 8th goal field).
- **Uninstall protection is a status row** in Settings: Android has its own off switch, so the app only shows On/Off and
  sends the owner there. Turning it off is still recorded and still alerts partners.
- **Themes are a small framework** (`ui/AppTheme`): wallpaper colours plus Terminal, 8-bit and 80s neon. State colours
  keep their meaning in every theme and a test checks contrast. Retro themes need Android 10+. The report page is not themed.
- **Names:** anyone renames themselves (`/v1/name`) and any member renames a group (`/v1/groups/rename`); members are told.
  Protocol level stays 3 (new endpoints only).
- **Setup and the Guide share one On/Off list** (`dns/SetupStatus`); "Block connections without VPN" is on it, with off as the good state.

## D-050 — The licence is AGPL-3.0-only

**Date:** 2026-12-14 · **By:** both copyright holders, as reported by the maintainer · **Status:** accepted

The project is AGPL version 3, with no "or later" clause. Store listings and recipes say `AGPL-3.0-only`.

## D-051 — One ad blocker, the "Ads, trackers & malware" block list

**Date:** 2026-12-15 · **By:** the maintainer (plan 29 C) · **Status:** accepted

The separate ad switch in Settings and its StevenBlack list are gone. A phone with it on is moved once to the HaGeZi list
on Block, with list downloads on (`data/AdListMove`); its old file is deleted. Ad blocks keep the 60-second answer that
block lists already had, not the old switch's hour, so "Always allow" fixes a broken site within a minute.

**Why:** two ad blockers with two sources, two downloads and two on/off answers, and nobody could say which one was working.

## D-052 — Terminal, 8-bit and 80s neon themes removed

**Date:** 2026-12-15 · **By:** the maintainer · **Status:** accepted, amends D-049

Wallpaper colours, Nord, AMOLED and Paper stay. A phone using a removed theme goes back to wallpaper colours.

## D-053 — Public DNS gives way to the network's own after 10 minutes

**Date:** 2026-12-15 · **By:** the maintainer · **Status:** accepted

In Automatic, public DNS (Cloudflare, Google) answers when the network's own is slow or fails, then goes first for at most
10 minutes or until the network changes. Before, it stayed first until the network's own happened to answer faster.

**Why:** one slow moment could send lookups to public DNS for hours. **Cost:** where the network's DNS is really down, one
lookup in each 10 minutes waits about 0.6 seconds longer.

## D-054 — A new phone keeps the server's id and changes its key

**Date:** 2026-12-15 · **By:** the maintainer (plan 28) · **Status:** accepted

Moving to a new phone puts the new phone's public key on the existing server record. Partners, groups, links and earlier
reports stay where they are. The old phone signs the move, behind the same strict-mode wait as leaving the server. If it's
gone, any one partner who can read the report approves with a code from the new phone, and their device proves it holds its
key. If the old phone checked in within the last hour, it gets an hour to stop it. Groups move. There is no undo.

**Why:** copying everything to a new id would rewrite every partner and group record and lose the reports, which are sealed
to the id. A partner's browser can only decrypt, so it opens a sealed number instead of signing.

**Cost accepted:** a wrong approval replaces the real phone until its owner invites their partners again. A server restored
from a backup made before a move trusts the old phone, so the move has to be done again. Protocol level stays 3.

## D-055 — Pausing blocking for 10 minutes keeps the filter on

**Date:** 2026-12-15 · **By:** the maintainer (plan 30) · **Status:** accepted

A pause lets what would be blocked through and writes it in the log; the filter, screen checks and the VPN keep running, so
there is no "filter stopped" alert. It ends by itself after 10 minutes, on the boot clock. The browser's secure-DNS guards stay
blocked so lookups don't leave the log. A risky site that opens (address bar shows it; without the accessibility service,
the lookup) alerts partners by category at once; a clean pause is a report line only. Two pauses in any 24 hours start at
once; later ones wait like other loosening actions (`PAUSE_BLOCKING`).

**Why:** the quick fix for a harmless block was turning the VPN off, which stops all watching and alarms partners.
**Cost accepted:** a risky site on no list is caught only by screen checks; pages already loading can finish after the
pause. Android may keep an old blocked answer for up to a minute (the tunnel is restarted at start and end; unproven).

## D-056: the strict-mode wait can be 10, 15 or 20 minutes

**Date:** 2026-12-21 · **By:** the maintainer (plan 28 section 3) · **Status:** accepted

The owner chooses how long strict mode's wait is: 10 minutes (default), 15 or 20. Nothing longer, no lockdown. A longer
wait applies at once and is a report line; a shorter one starts only after the wait now in force, and partners get an
alert when it is chosen (it is a loosening). A request already running keeps the wait it began with, because the time it
opens is fixed when it is made. The 15-minute window after the wait is unchanged. A partner can still skip the wait, and
uninstalling stays possible (D-012).

**Why:** 10 minutes is short for someone who knows their bad moments last longer, and 1 hour (the earlier proposal) was more
than the maintainer wanted.
**Cost accepted:** the setting is local, so someone can still pick 10 again; the cost is that it takes the longer wait to
take effect and partners hear of it.

## D-057: removing a block rule is a report line, not an alert

**Date:** 2026-12-21 · **By:** the maintainer · **Status:** accepted

Removing a site rule or un-blocking an app writes `svc block rule_removed` / `app_unblocked` with no detail. Partners see
"Removed a block rule" or "Stopped blocking an app" in the report, as an info line; nothing is sent at once. The site or app
is never named (alert and feed text is server-readable). Strict mode's wait still applies to the removal itself.

**Why:** it closes a gap (removal told partners nothing) without teaching partners to ignore alerts, since people tidy
rules for ordinary reasons.
**Cost accepted:** a partner learns of a removal at the next report, not within minutes, and not which site.

## D-058: development rules while Focus Fence is on F-Droid

**Date:** 2026-12-21 · **By:** the maintainer asked for the rules; the specifics are Claude's proposal, change any of them · **Status:** accepted

F-Droid builds our tagged source on its own timing, ships our signature if its bytes match ours, and its users run older
versions for days or weeks. So: the key, application ID, tag form, APK file name and the version literals in
`app/build.gradle.kts` stay as they are; a release adds its fastlane changelog (`check_release.py` enforces it); the
release commit gets a fork build before the tag; builds are tried as `-rc` tags (which F-Droid ignores) and the real tag
goes on the same commit; urgent fixes ship on GitHub first; anything a reviewer compares (permissions, hosts, models,
default-on network use) needs a stated reason. Full list: [`docs/fdroid.md`](docs/fdroid.md) → "Rules while listed".

While the first merge request is open, `main` takes no app changes (2026-12-21): app work waits on a branch until the
listing merges. Docs, tests, `server/` and tools are unaffected.

**Why:** a mistake in the store can't be recalled, and a recipe or byte mismatch silently stops updates there.
**Cost accepted:** a release takes one more step (the fork run) and one more tag (the rc), and store users get fixes later
than GitHub users.

## D-059: making self-hosting easy, and never hosting for people

**Date:** 2026-12-21 · **By:** the maintainer · **Status:** accepted

Partners still need a Focus Fence server and the project will not run one for people. Instead the setup gets much
easier ([plan 32](docs/plans/32-easy-self-hosting.md)): one installer that serves a home computer or a rented server,
no domain to buy, a doctor command, backups and optional updates handled for the owner. The guide may name a few outside
services (a server host, a tunnel) as examples with the reason. Scan-to-connect and an in-app guide are wanted, but later.

**Why:** the no-account, no-cloud promise and never holding anyone's reports matter more than the convenience of a hosted
option; the real obstacle is setup effort, and that can be removed without hosting.
**Cost accepted:** someone in each group must run a machine, and a home setup depends on a tunnel service (Tailscale Funnel
is beta).
