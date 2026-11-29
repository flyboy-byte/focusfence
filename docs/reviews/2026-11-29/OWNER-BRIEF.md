# Implementation-owner briefing: audited feedback drop

**Audited 2026-11-29 against `249a20c` (app 3.1.8 source).** `origin/main` still pointed to that commit when checked.
PR #178 is the only open PR returned by the repository search. This is a supporting assessment for whoever owns
implementation, not a new roadmap, a runtime patch, a release request or permission to merge.

**Read:** this briefing → the relevant finding in [the detailed assessment](README.md) → source → existing project
specs/decisions. Revalidate against your working revision; do not apply a fix solely because this drop recommends it.
Private originals, full log analysis and exact event correlations are in the separately supplied local review packet,
not on GitHub. The public figures are invented illustrations, not image evidence.

## The useful part first

Three defects have strong code support. Prioritize these before building a new account system or changing timeouts.

| Finding | Actual mechanism | First useful implementation check |
|---|---|---|
| **F12: feed drops equal-timestamp rows** | Server assigns a batch one timestamp; phone advances its cursor after the first row, rejecting later rows with that timestamp | Batch two different important alerts at one timestamp; both must route and survive locally; a retry must not replay them |
| **F08: flag total follows legacy storage** | `Digest.add` counts `kept`, while current automatic thumbnail upload uses `flagged` independently of that legacy save | Run `flagged=true, kept=false` and the inverse through the digest; separate flag decisions from retained files |
| **F02: scores describe different inputs** | Highest-risk crop/whole verdict is saved alongside whole-screen label scores; body maxima also merge across inputs | Preserve the winning input's identity and matching scores through review; test conflicting whole/crop results |

**Pinned code evidence:**

- F12: [server batch timestamps](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/server/src/main/kotlin/app/focusfence/server/Store.kt#L335),
  [server feed boundary](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/server/src/main/kotlin/app/focusfence/server/Main.kt#L725),
  [client guard](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L440),
  [client cursor advance](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L452).
- F08: [digest count](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/app/src/main/java/app/focusfence/dns/Digest.kt#L94),
  [storage and queue decisions](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/app/src/main/java/app/focusfence/monitor/ScreenCapture.kt#L394).
- F02: [winning verdict](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/app/src/main/java/app/focusfence/monitor/ScreenCapture.kt#L325),
  [stored whole-screen scores](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/app/src/main/java/app/focusfence/monitor/ScreenCapture.kt#L416).

F08 was executed against the current pure Kotlin source in a temporary harness, in both directions. F02 is a
source-confirmed data-path mismatch with privately observed UI disagreement. F12 is a source-confirmed boundary
error with a deterministic trace; no Android feed reproduction or particular missed alert is claimed.

For F12, checking each response row against the starting cursor can address the immediate within-batch loss.
It does not establish safe handling of a later append with the same timestamp. Consider stable event ordering and
compatibility before choosing a complete fix. This drop intentionally does not prescribe a wire format.

## What is already there, and should not be rebuilt

- **F09 update recovery:** Settings → Check now fetches an offer and opens Home with `EXTRA_SHOW_UPDATE`;
  `MainActivity.showUpdateIfAsked` calls `undismiss`. A failure callback changes the installer to Failed. The reported
  stranded-update behaviour still needs a phone reproduction, distinguishing banner dismissal from backing out of
  Android's installer. Investigate first; do not report a universally missing retry action as a confirmed code bug.
- **F11 delivery:** `partnerSide` combines newly read lines by severity; `notify` uses one slot per partner/category.
  [`emailsAlerts`](https://github.com/flyboy-byte/focusfence/blob/249a20cea04df4ea1a47ae7570f0bad06e80e895/server/src/main/kotlin/app/focusfence/server/Store.kt#L77)
  suppresses email when an app reader is active. Quiet hours and held summaries already exist. Repeatedly updating
  a slot can still interrupt, and these mechanisms do not group semantic incidents. Extend/test them; do not add a
  parallel alert system. Fix F12 before interpreting low received-alert counts as successful noise suppression.
- **F04 correction:** local review answers record feedback and delete a local copy. D-037 intentionally does not
  allow cancelling an automatic share, and intentionally has no daily cap. Clearer wording is compatible; new
  partner-visible correction annotations need a design decision. Do not “fix” the missing cancellation as a bug.
- **F10 identities:** D-042 already defines one partner with several key-bearing devices. Plan 14 chose no user
  accounts. Invitations, report readers and operator admin are different roles. Scope navigation over the existing
  `/c/`, `/j/`, `/p/` and `/admin` journeys before proposing a new login or account database. D-042 deliberately
  trusts possession of a valid invite and seals automatically; do not reintroduce the discarded owner-approval
  step as though it were a missing requirement.

Code starting points: `ui/SettingsFragment.checkForUpdate`, `update/Updates`, `MainActivity.showUpdateIfAsked`,
`sync/SyncWorker.serverFeed/partnerSide/notify`, `server/Store.Partner.emailsAlerts`, `dns/AlertPrefs`,
`server/Alerts.toPartners/flushHeld`, `ReviewActivity.answer`.

## Remaining feedback, with the right confidence

| Finding | Classification | Appropriate next step |
|---|---|---|
| F01 review title and delivery explanation | UI clarity issue supported by source | Name local review separately from final flags; avoid implying a read receipt |
| F03 body/context/suggestive decisions | Existing policy with accuracy concerns; not all policy is a coding error | Evaluate region provenance, context bypass, unavailable-model fallback and demographic boost on balanced fixtures |
| F05 old key / Advanced | Requested cleanup | Remove the obsolete UI, audit remaining file/key references, deliberately handle any old data; avoid a needless migration framework |
| F06 silence | Investigation, not proven false detection | Correlate the affected sender with server check-ins and reconnection; one reader's log cannot identify another device's cause |
| F07 network responsiveness | Investigation, not proven bandwidth regression | Use existing DNS latency/error/network fields; run comparable controlled cases before adding more logging |
| F09 update retry | Reported recovery/discoverability issue | Exercise existing recovery and installer lifecycle paths on a phone |
| F10 server/account page | Scope, not a build commitment | Map roles and authorization; keep standalone filtering independent |
| F11 alert overload | Product concern plus proposed delivery work | Measure interruptions by incident, preserve real evidence, avoid swallowing new protection/approval events |

Do not solve all false positives by increasing a single threshold. `ScreenCapture` selects among body, context,
suggestive and fallback branches. Some branches deliberately bypass an exposure requirement; that behaviour needs
evaluation and accurate explanation rather than an assumption that the second model always vetoes the first.
Box coordinates are currently discarded, so these logs cannot identify the exact false-positive body region.

## Fit with the project's direction

Keep DNS-only routing, visible capture, optional capture/server layers, removable software, sealed reports and blurred
thumbnails. Follow D-032's existing theme/list/rank UI conventions. Follow D-041 for protocol changes and the locked,
additive event-log format. Server/protocol/partner data/updater changes follow the PR route in D-043; changes needed
on both ends deploy the server first. Release only when separately requested.

D-036's silence signal means no check-in, not confirmed uninstall. A 12-hour threshold and staged escalation are
options to discuss; neither is approved here. They do not repair image classification or the equal-timestamp feed
loss. Preserve D-037's no-cancel/no-daily-cap decision unless the maintainer explicitly revises it. Those constraints
still permit better classification, clearer explanations and grouped interruptions while preserving the trail.

## Practical handback to implementation

1. Revalidate F12/F08/F02 at your current revision, then add meaningful regression coverage for the affected paths.
2. Show what changed in behaviour and what remains uncertain. A fixed digest count does not prove a partner read
   a thumbnail; a server acknowledgment does not prove a phone notification appeared.
3. Run the detailed report's partner-phone matrix, especially a same-timestamp mixed-severity batch, retry after
   cursor persistence, background app delivery, quiet hours, genuine protection changes and approval requests.
4. Choose minimal fixes within the existing architecture. Treat incident grouping, annotations, account journeys
   and timeout changes as separate design choices; this information drop is not an order to build all of them.
5. Keep the private packet private. Use general or invented fixtures in code, tests and public discussion.

## Audit outcome

The earlier assessment overstated missing systems in places. This revision acknowledges existing update recovery,
phone batching and email fallback; classifies intentional no-cancel behaviour correctly; lowers confidence on
unreproduced lifecycle symptoms; and adds the equal-timestamp feed defect. The detailed findings preserve the IDs
for follow-up, while this briefing supplies the implementation owner with priorities and boundaries.
