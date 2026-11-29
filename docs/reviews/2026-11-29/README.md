# Feedback review and product assessment — 2026-11-29

**Implementation owner: start with [the audited briefing](OWNER-BRIEF.md).** It separates reproducible defects,
intentional behaviour, investigations and optional proposals, with pinned code references. This detailed report
is supporting material, not a replacement for the project decisions or the implementation owner's judgment.

**Scope:** one review package for screen-check accuracy, review clarity, partner delivery, reliability, update
recovery and account/server journeys. Follow-up product feedback is incorporated as general requirements; private
examples and the original wording stay in the local review packet.
**Baseline inspected:** app 3.1.8, server 2.1.0; source commit `249a20c`.
**This PR documents findings and proposed work. It changes no runtime behaviour or thresholds.**

**Assessment update:** a standalone synthetic Kotlin probe compiled all current pure `dns/` sources and reproduced
the report-count mismatch and context-policy behaviour. No Android service or model inference was run by that probe.

## Assessment

The direction is sound: a useful standalone DNS filter, with optional, visible screen checks and optional partner
accountability. The next milestone should be **trustworthy explanations and delivery**, before broader distribution
or more detection features. A partner must be able to distinguish an uncertain model result from a confirmed action
by the person, and the owner must know whether a picture is local, queued, uploaded or available to a partner.

The current implementation has meaningful safeguards: DNS-only routes, on-device classification, a separate local
review store, blurred partner thumbnails, sealed reports, explicit settings friction and recorded protection changes.
Those boundaries are worth preserving. They do not make a model's result accurate, a queue entry a delivery receipt,
or a passing JVM test evidence of Android lifecycle behaviour.

The most actionable problems are explainability defects we can establish from source. Detection calibration also
needs work, but this review is not a balanced benchmark and cannot supply a precision or recall estimate. Several
frames from the same sequence, or the same card in overlapping screenshots, are not independent examples.

## Evidence and limits

- **Source confirmed:** the paths and branches cited below were inspected at the baseline commit.
- **Phone observed:** supplied screenshots demonstrate what the UI displayed. They do not, by themselves, prove a
  partner received the corresponding item or that a depicted model label is correct.
- **Locally analysed:** the supplied export was parsed with `tools/analyze_logs.py`. It identifies a 3.1.8 run. Raw
  records, personal settings, timelines, apps, content, names, counts and original images stay outside this PR.
- **Synthetic reproduction:** current pure Kotlin sources compiled and ran in a temporary harness outside the repo.
  It reproduced F08 in both directions and exercised F03 context/suggestive decisions with invented inputs.
- **Not reproduced:** no new phone run, server-side investigation or model-inference replay was performed for this
  documentation PR. This harness is not a full Android build or end-to-end delivery test.
- **PR audit:** #178 is the only open PR returned by the repository search at this audit. No review comments were
  returned. Existing finding IDs are kept so the implementation owner can track outcomes without separate issues.

Original screenshots are indexed in a local-only gallery with IDs E01–E16 and links to the findings below. They are
not public attachments: their browser content, timestamps and names violate the repository's public-data rule.
The two figures here are **synthetic illustrations**, with invented values, not redacted phone captures or model
measurements. They make the public report understandable without exposing a person's activity.

## Priority and proposed order

| ID | Priority | Finding | Evidence strength | Next deliverable |
|---|---|---|---|---|
| F01 | P1 | Local review is labelled as partner-level flagging | Source + displayed UI | Distinct review and delivery states |
| F02 | P1 | Headline and score breakdown can describe different inputs | Source + displayed UI | Preserve the winning input's provenance |
| F03 | P1 | Detection calibration and policy trade-offs need evaluation | Existing policy; negative examples reviewed privately | Evaluate the whole decision pipeline on a balanced fixture set |
| F04 | P2 | Local-review feedback is separate from intentionally uncancellable sharing | Expected behaviour; explanation/proposal | Clarify semantics; assess annotated corrections |
| F05 | P2 | Legacy key controls obscure the active sharing path | Source + displayed UI | Remove the obsolete control with an explicit data-retention migration |
| F06 | P2 | Silence notification is evidence of absence, not cause | UI observed; cause unestablished | Two-device/server correlation before changing the silence policy |
| F07 | P2 | Intermittent DNS slowness needs cause-specific investigation | Local diagnostic review; cause unestablished | Reproduce a slow lookup/network transition and compare controlled runs |
| F08 | P1 | Report flag totals follow legacy image storage, not flag decisions | Source + synthetic Kotlin reproduction | Count decisions separately from storage and delivery |
| F09 | P2 | Update recovery needs a discoverability/lifecycle check | Existing recovery path; reported failure not reproduced | Test cancellation before deciding a UI/state fix |
| F10 | P2 | Account/server navigation and partner onboarding need a coherent scope | Product requirement; not a demonstrated server defect | Define roles, navigation, recovery and authorization |
| F11 | P1 | Repeated uncertain events can overwhelm partner attention | Design risk; partial batching already exists | Evaluate incident grouping beyond existing batching |
| F12 | P1 | Equal-timestamp feed entries after the first can be skipped | Source-confirmed cross-component defect; synthetic trace | Lossless batch processing and cursor regression tests |

Priorities indicate the recommended stabilization order, not the strength of a claim or a mandate to implement a
particular design. F02/F08/F12 are code defects; F03/F11 need evaluation; F04 describes intentional behaviour;
F06/F07/F09 need investigation; F10 is scope. Keep those distinctions when turning this drop into implementation work.

## F01 — Name local review separately from partner flags

**Problem:** `ReviewPolicy.shouldKeep` retains a local copy at the review percentage. It does not require
`ScreenCapture`'s final `flagged` decision. Yet `review_title` says “Review flagged screenshots”, and each row offers
“Send blurred to partners…” without showing whether an automatic send exists.

**Expected:** a review candidate is labelled as local review. An actual partner flag and its delivery state are
shown separately. A model score is described as a model score, not a probability that the person did something wrong.

**Generic reproduction:** enable owner review and classify a synthetic input whose risk score exceeds the review
bar but whose body check and partner policy reject it. Open the review list. It should not imply a partner alert.

**Source:** `dns/ReviewPolicy.kt:shouldKeep`, `monitor/ScreenCapture.kt:processInner`,
`ReviewActivity.kt:row`, `res/values/strings.xml:review_title`.

**Acceptance:**

- A local-only candidate, a partner flag, a queued share and an uploaded share have distinct wording.
- Opening a candidate or answering it never implies that a partner received it.
- The list explains why a candidate is retained without burying delivery information in Advanced settings.

## F02 — Keep score, label and input together

**Problem:** `ScreenCapture` chooses the highest-risk verdict between the whole screen and its crops, then saves
that verdict beside `Signals.scoresCompact(scores)`, where `scores` is still the **whole-screen** output. Body scores
are merged across inputs too. Thus the headline, breakdown and body result can each come from different regions.
This is a provenance defect; contradictory displayed numbers alone do not prove the model calculated incorrectly.

![Synthetic example of the score-provenance problem](score-provenance.svg)

**Generic reproduction:** use invented results: whole screen neutral 88%, risky 6%; one crop risky 72%. The current
save path can display the crop's 72% headline with the whole screen's 6% breakdown. No private image is needed.

**Expected:** show which input won, its own label scores, and the source of any body detection. If multiple regions
contribute, label them separately rather than making one apparent verdict.

**Source:** `monitor/ScreenCapture.kt:checkRegions`, `RegionResult`, `ReviewStore.save` call;
`dns/ImageRegions.kt:mergeBody`; `dns/ReviewPolicy.kt:breakdown`.

**Acceptance:** a pure-data regression test with different whole-screen/crop scores fails on the old save behaviour;
review and partner explanations identify the correct input. Existing stored reviews remain readable. Any new log
fields are additive and follow `docs/specs/event-log.md`.

## F03 — Evaluate automatic-send decisions, not just classifier scores

**Problem:** a body-model score over `BodyCheck.CONFIRM` selects the `body` branch immediately. Suggestive results
can also become flags through sensitivity or context. `BodyCheck.judged` adds a score boost when selected female
classes are found. Each is a policy heuristic, not independent evidence of intent or a guarantee of exposure.
Whole-screen and crop maxima can combine unrelated evidence.

Negative examples require investigation at both model stages. The presence of a body check does not eliminate
false positives, and ordinary clothing must not be presumed sexual merely because a covered-part class fired.

**Expected:** policy decisions are evaluated on a consented or synthetic, balanced set containing benign people,
ordinary clothing, non-person scenes, suggestive material and explicit positive controls. Region-level decisions
must remain attributable to the same visual input.

The context branch can select a flag even when the body check returned `NONE`: it runs before the `body != null`
rejection branch. A synthetic score above `CONTEXT_FLAG` demonstrates that path. Thus a successful body check is
not a universal exposure gate. Separately, `NudeDetector` discards box coordinates and retains per-class maxima,
so the retained data cannot show where a questionable part was detected. Preserve enough input provenance to
evaluate these decisions without retaining additional clear images or uploading private debugging data.

**Source:** `dns/BodyCheck.kt:classify/confirm/judged`, `monitor/NudeDetector.kt:detect`, `dns/Sensitivity.kt`,
`monitor/ScreenCapture.kt`'s `why` selection, `dns/FlagPolicy.kt:contextFlag`.

**Acceptance:**

- Record the evaluation set and pass criteria before changing thresholds. Measure local review false positives,
  partner flags, queued sends and missed positive controls separately.
- Exercise all sensitivity settings, context on/off, whole-screen/crop disagreement and unavailable body model.
- Review whether demographic score boosting is justified; evaluate removal as a policy change, not a silent tweak.
- No claim of general accuracy from a hand-picked collection of negative examples. No blanket threshold increase
  that fixes these examples by hiding genuine positives.

## F04 — Show what “Not a problem” changes

**Existing behaviour (intentional under D-037):** `ReviewActivity.answer` logs a `rev` answer and deletes the review image. It does not update
`ShareQueue`. Automatic shares are queued independently by `ScreenCapture` after its final flag decision. The review
store contains no reliable link to the queue's state. A user can reasonably believe a correction stopped an alert
when it only removed their local copy.

![Synthetic proposed state presentation, not an implemented screen](review-states.svg)

**Recommended UI clarification:** state explicitly that feedback does not silently undo partner evidence. There is
no missing cancellation feature to restore: D-037 deliberately permits a note, not cancellation, and has no daily
cap. An annotated-correction feature would be new work requiring an explicit design decision. Before/after sending, a
correction should have a deliberate, visible meaning. Recommended direction: attach a correction or owner note to
partner evidence while preserving the accountability trail, rather than silently deleting it. This is a proposal,
not approval to change retention, partner data or the protocol in this docs PR.

**Source:** `ReviewActivity.kt:answer`, `sync/ShareQueue.kt:enqueue/addNote/claim/sent`,
`monitor/ScreenCapture.kt` automatic-share branch; `dns/AutoShare.kt`.

**Acceptance:** pending, uploading, failed/retrying and sent cases have deterministic behaviour; feedback during an
upload cannot be accepted then lost. “Uploaded” must not be labelled “seen by partner” without a read receipt. New
partner payload shapes require the protocol-window process in AGENTS.md.

## F05 — Resolve the old key field and retention wording

**Problem:** Screen checks → Advanced still has “Old partner key (optional)” and says images are not kept without it.
That key controls `saveEncrypted`, while `ShareQueue`'s thumbnail path depends on enrollment, not that pasted key.
Owner review is another separate retention path. The broad wording makes these paths sound like one system.

**Expected:** the main UI describes the current sealed partner-report path and owner-local review separately.
The requested direction is to remove the obsolete key control, not to redesign its cryptographic setup UI. First
check existing encrypted files and document their expiry/deletion or migration. Do not delete existing evidence as
an incidental UI cleanup. Reorder Advanced around frequency, sensitivity and retention; make local review and
partner sharing understandable without nested explanations or a pasted key field.

**Source:** `monitor/ScreenCapture.kt:partnerKey/saveEncrypted`, `sync/ShareQueue.kt`,
`res/values/strings.xml:monitor_key_unset/monitor_section_key`, `MonitoringFragment.kt`.

**Acceptance:** a new user can explain what remains local, what is encrypted, what is blurred and what is queued,
without supplying a cryptographic key manually. Docs and privacy wording match every remaining path.

## F06 — Investigate silence without assuming a filter outage

**Observed:** a supplied notification displays the server's missing-check-in warning. Its wording lists several
possible causes; it does not claim to know which happened. That is appropriate uncertainty.

**Not established:** which device caused the warning, whether it was a false positive, or whether Android background
scheduling, connectivity, the server or a genuine shutdown caused the gap. One phone's export cannot establish
another phone's availability. A later successful check-in cannot disprove an earlier silence interval.

**Source:** `server/Alerts.kt:sweep/checkedIn`, `server/Store.kt:markSeen`, `sync/SyncWorker.kt`.

**Acceptance:** correlate the affected device's heartbeat history, server alert time and resumed-check-in notice;
run controlled offline and background-idle cases with two devices. Keep protection state and connectivity state
separate. Do not stretch the timeout merely to suppress an uninvestigated warning.

## F07 — Separate DNS responsiveness from internet throughput

**Finding:** the supplied diagnostic export is usable and contains network and forwarding diagnostics. Aggregate
success or a typical latency window cannot exclude occasional slow resolution. Likewise a DNS-only route does not
prove that a reported slowdown has no app-related cause.

**Not established:** a throughput regression, the carrier's fault, or whether DNS, reconnection, scheduling or another
app caused the perceived slowdown. Window p95 summaries are not a global request-latency percentile.

**Acceptance:** compare the same safe endpoints/network with filtering on and off; check DNS retries and tail
latency, transitions and validated-network state. Use existing diagnostics first. Add instrumentation only for a
specific unanswered failure, following the locked, additive log schema. Never widen the tunnel to measure traffic.

## F08 — Count flags independently of legacy image retention

**Problem:** `Digest.add` increments `flaggedShots` for `kept == true`, not `flagged == true`. In `ScreenCapture`,
`kept` indicates a successful save through the pasted-key encrypted-image path. A final flag can have `kept=false`
while its blurred thumbnail is uploaded through the current report-key path. Conversely, an unflagged image retained
in the legacy `ALL` mode can contribute to the “Flagged” total. The report UI displays that total separately from the
thumbnail list, so the two views can disagree.

**Synthetic reproduction on current Kotlin source:**

| Input shot record | Actual `flagged_shots` contribution | Why wrong |
|---|---|---|
| `flagged=true, kept=false` | 0 | A final decision is omitted because legacy storage was unavailable |
| `flagged=false, kept=true` | 1 | Storage is misreported as a positive decision |

The temporary harness compiled the current pure `dns/` sources and asserted both actual results. It did not emulate
a phone or inspect a decrypted partner report. This is a reproducible logic defect, not evidence that every deployed
report has been observed with the wrong total.

**Source:** `dns/Digest.kt:add/build`, `monitor/ScreenCapture.kt:processInner`,
`server/src/main/resources/static/report.js:merge/render` (`flagged_shots`, headline statistic and Screenshots tab).

**Acceptance:** count final decisions, local retention, queued/uploaded thumbnails and manual shares separately.
Explicitly define fallback semantics for old records without `flagged`; preserve compatibility. Regression checks
must cover both rows above plus score-only mode, missing legacy key, manual shares and an uploaded automatic flag.
A displayed upload count must not imply a partner read receipt. Apply the protocol-window rule if payload shape
changes; do not casually repurpose a public field without checking existing readers.

## F09 — Recover updates after dismissal or installer cancellation

**Reported symptom:** after closing an update, the user cannot find a way to resume the built-in update journey.
This is a reported usability/recovery problem, not yet a reproduced assertion that all retry paths are absent.

**Source check:** Home dismissal persists `dismissed_tag` and hides that offer. A deliberate recovery path exists:
Settings → Check now → `Updates.fetchOffer` → `Updates.homeIntent` → `MainActivity.showUpdateIfAsked` → `undismiss`.
However, Home hides the action while `Installer.State.Confirming`. A failed installer callback can restore it, but
leaving Android's confirmation UI and returning without a failure result needs a real phone test. Retrying a check
and recovering an existing installation attempt are separate operations.

**Expected:** a persistent Updates entry shows the available version and an explicit Resume/Retry action. Closing a
banner hides the interruption, not access to the offered update. A check failure says so; it is not “up to date”.

**Source:** `update/Updates.kt:pendingOffer/dismissBanner/undismiss/homeIntent`,
`ui/SettingsFragment.kt:checkForUpdate`, `MainActivity.kt:showUpdateIfAsked/onNewIntent`,
`ui/HomeFragment.kt:showInstall`, `update/Installer.kt`, `update/UpdateActivity.kt:InstallResultReceiver`.

**Acceptance:** dismiss and reopen; Settings → Check now; cancel/back out of installer confirmation; leave and return
to the app; process restart; lost connection/download failure; install-permission refusal; verified APK ready but
not installed. Each ends in a visible, usable action without clearing app data. Preserve package, version and signer
checks. Updater implementation changes require the PR/review process in AGENTS.md; this assessment changes none.

## F10 — Scope account and server journeys without requiring an account for filtering

**Requirement:** give the app an understandable link to its configured server and make partner onboarding easy to
find on that server. Clarify the user-facing account model before adding credentials or a new identity database.
Plan 13's person/devices model and current partner-device keys are the baseline. Plan 14 explicitly chose
no user accounts; this feedback reopens **scoping**, not permission to add mandatory accounts. Plan 09 is historical context,
not authority to restore superseded login or pairing flows.

**Scope deliverable:**

- Map roles: phone owner, invited partner and server operator. Explain who can invite partners, see a report,
  manage devices and operate the server. An ordinary owner must not land in operator administration.
- Add a clearly named Open server entry tied to the configured server, with connected/enrolled state. Define the
  destination and signed-out/expired-session behaviour before coding it.
- Design a simple server home with Add a partner / Join an invitation and existing reports as appropriate to the
  authenticated role. Public landing-page buttons may start a journey; they must not expose device or partner lists.
- Specify sign-in, another-device enrollment, recovery/lost-device revocation, logout and key rotation. Authentication
  is not permission to decrypt a report; a new device still needs the existing key-sealing authorization flow.
- Keep the standalone filter usable without server enrollment. Do not send a phone secret in a URL or reuse the
  operator's admin session as the owner's account.

**Existing entry points:** invitations use `/c/{code}` or `/j/{id}`, readers use `/p/{token}`, operator administration
is `/admin`, and owner invitations use signed `/v1/invites` requests. A generic Open server link does not authenticate
an owner or authorize partner administration. Prefer connecting these existing journeys before proposing another
login system or a server-side owner control panel. Never copy an owner device private signing key into a browser.

**Acceptance:** a short journey map and permissions matrix are reviewed first, then owner/partner/operator paths
are tested separately. No new account system or server page is implemented by this PR.

## F11 — Treat partner attention as a delivery requirement

**Problem:** repeated frames, uncertain classifications and repeated connectivity notices can produce many
interruptions about one underlying situation. Sending every event separately can make the next important alert
less useful. Better detection and better delivery are both necessary; a mail quota alone does not solve this.

**Current boundaries:** phone `partnerSide` already batches newly read feed lines by severity and `notify` reuses
one notification slot per partner/category. `Store.Partner.emailsAlerts` suppresses email while an app device has
read the feed within `APP_QUIET_MS` (currently three days). These are existing anti-duplication behaviours to
preserve/test, not missing systems to build again. Notification-slot reuse can still re-alert on subsequent syncs;
it is not semantic incident grouping. Server `Alerts.toPartners` stores feed entries before email routing; partner preferences,
quiet hours and held messages already exist. `mayEmail` enforces address/global caps. When a cap refuses immediate
email, the feed remains, but `sendLines` does not itself enqueue that refused message for later email. Phone
notifications follow their own feed preferences. Inspect all routes together before claiming a backend throttle
prevents phone notification overload.

**Proposed direction, not an implemented policy:**

1. Improve the detection decisions in F02/F03. Do not hide a systematic false positive solely by muting its alert.
2. Group related events into an incident, with one initial interruption and later updates/counts visible in the
   report. Define grouping keys, duration and escalation before choosing numbers. Mere shared app identity must
   not join unrelated events indefinitely.
3. Separate delivery identity from detection identity. Retried syncs, re-sent report slices and the same incident
   switching between app delivery and email fallback must not create unintended duplicate interruptions. Preserve
   the existing route choice and legitimate delivery to different approved reader devices.
4. Keep explicit protection changes and partner approval requests timely. A repeated uncertain image is different
   from a new filter-off event. Grouping must not swallow the latter or postpone approval beyond its useful window.
5. Show local review, active incidents and delivery state in the app. Give partners an intelligible summary and a
   way to inspect detail; preserve the evidence trail and owner correction from F04.
6. Define what capped/throttled delivery means: pending summary, feed-only, retry or deliberate suppression. Measure
   interruptions and delivered incidents separately from raw detection volume, without uploading private content.

**Source:** `server/Alerts.kt:toPartners/sendLines/mayEmail/flushHeld`, `dns/AlertPrefs.kt`,
`sync/SyncWorker.kt:serverAlerts/partnerSide`, `sync/ShareQueue.kt`, `dns/Digest.kt`.

**Acceptance:** a written event→incident→route table, deterministic duplicate/retry tests and the two-phone matrix
below. Preserve different partners' quiet hours and alert choices. A new grouping protocol must obey D-041.

## Silence and removal: options to decide after testing

Silence is a missing heartbeat; it cannot by itself confirm an uninstall. Device-admin deactivation can be logged
before removal, but uninstall can prevent that record from syncing. Preserve detect-and-notify and removable
software; do not attempt VPN lockdown or uninstall blocking as a workaround.

| Option | Benefit | Cost / evidence needed |
|---|---|---|
| Keep the current silence threshold; group the initial warning and resumption | Preserves earlier notice while reducing repeated interruptions | Measure false warnings and delayed background sync first |
| Escalate in stages, with an early nonurgent status and a later alert | Separates temporary disconnection from prolonged absence | Requires explicit severity, timing and delivery semantics |
| Delay silence alerts to 12 hours | Tolerates long offline periods and background delays | A removed/disconnected phone can remain unreported for that interval; does not fix false image alerts |

**Recommendation:** keep the existing threshold while validating real sender/server gaps; first improve incident
routing and wording. Assess staged escalation after that. The 12-hour alternative is an open design option, not an
approved policy change or a claim that removal can be detected reliably. No timer changes occur in this PR.

## Partner-phone validation matrix

These are proposed controlled tests using invented or consented content. Existing packet evidence does not mark
this matrix passed. Record sender state, server acceptance, receiving-phone notification time and report availability
separately; upload success does not prove a notification appeared.

| Scenario | Expected observation |
|---|---|
| One real protection-off event, then restoration | One clear incident and an understandable restoration update; verify on the receiving phone |
| Repeated frames of one benign scene | Evaluate the classifier and incident grouping independently; no cascade of duplicate interruptions |
| Multiple events followed by a sync retry | No duplicate partner notification solely because the upload or feed read retried |
| Two genuinely different incidents | Both remain discoverable; grouping does not erase the second |
| Partner app backgrounded, then foregrounded | Delivery latency and catch-up behaviour measured; no claim of instant delivery from server acceptance alone |
| Notifications disabled or permission refused | App explains the missing delivery route and does not claim the notification was shown |
| Quiet hours and reduced-alert preference | Correct route/held summary for that partner; urgent-policy exceptions tested explicitly |
| Sustained loss of network, then reconnection | Silence warning and resumed status correspond to server check-ins, without asserting uninstall |
| Partner approval request amid repeated image events | Request remains visible and actionable; unrelated grouping does not suppress it |
| Two partners with different preferences | Each receives the appropriate route, without cross-partner deduplication or leaked report access |

## F12 — Do not discard same-timestamp alerts inside one feed response

**Source-confirmed defect:** `Store.addAlerts` gives every line in one call the same `now` timestamp. The feed endpoint
returns all entries newer than `after`. In `SyncWorker.serverFeed`, each row is compared with the **mutating**
`w.serverAlertT`, which is advanced to that row's timestamp immediately. The second line of the same batch therefore
fails `t <= w.serverAlertT` and is skipped before it is routed, held or saved locally. The next fetch asks for entries
strictly newer than that timestamp, so those skipped lines are not recovered by an ordinary retry.

**Synthetic trace, not an Android reproduction:** starting cursor 900; server rows `(1000, A)` and `(1000, B)`.
A is accepted and the cursor becomes 1000; B is skipped; the following request with `after=1000` returns neither.
This directly follows the server and client guards. It is not a claim that a specific supplied notification was lost
for this reason: the private packet contains no raw feed response proving that connection.

**Source:** `server/Store.kt:addAlerts`, `server/Main.kt`'s `/p/{token}/alerts` route,
`sync/SyncWorker.kt:serverFeed` (baseline lines 436–452). Pinned references are in the audited owner briefing.

**Acceptance:** preserve every eligible entry in an equal-timestamp batch, with no duplicate notification after a
successful cursor save. Test important/other/held/skipped rows and a repeated fetch; separately consider entries
appended with an existing timestamp between requests. Comparing to the starting cursor fixes the within-response
problem but does not alone solve every timestamp-collision case. Decide whether the durable event identity needs
a protocol-compatible change; do not merely silence a duplicate guard and create replay spam. Receiving-phone
validation must check that later important entries in a batch are delivered.

## State and recommended direction

| Area | Current assessment | Evidence still needed |
|---|---|---|
| Standalone filtering | Preserve as the independent core | On-device block/allow checks, exclusions under strict mode, upgrade/reboot continuity |
| Screen checks | Working capture pipeline; result explanations and calibration need stabilization | Input provenance, balanced decision evaluation, corrected feedback semantics |
| Partners and groups | Built; prior handoff records two-phone use | Timed end-to-end alert, queued image, strict approval, reconnect and key-rotation scenarios |
| UI | Focus on understandable states before another redesign | Owner/partner can distinguish local review, flag and delivery without help |
| Reliability | Diagnostics can support investigation; they do not prove every lifecycle path | Background idle, network loss/recovery, app update and screen-off cost under controlled conditions |
| Self-hosting/admin | Shipped paths exist; not re-audited or live-tested here | Install/upgrade/rollback and authorization checks on the supported deployment paths |
| Distribution | Stabilization before expanding reach | The acceptance checks below, then revisit the parked F-Droid work |

Recommended sequence: **F12 feed completeness and F08 counts → F02 provenance and F01 explanation → F03 detection
calibration → F11 grouping beyond existing batching → F05 Advanced cleanup and F09 recovery investigation**.
Run the partner matrix alongside those changes; scope F10 independently without blocking correctness fixes.
F04 annotation, new accounts and silence escalation remain proposals. Preserve optional server and capture layers,
visible monitoring, removable software, DNS-only routes, sealed reports and blurred thumbnails. More flags are not
a useful success metric by themselves; fewer unexplained or misleading partner events are.

## Exit checklist for the next implementation batch

- [ ] Equal-timestamp feed batches retain all eligible rows and retry without duplicated interruptions.
- [ ] Dismissing or backing out of an update leaves a discoverable resume/retry action.
- [ ] Candidate vs flag vs delivery states are distinct, including offline/retry states.
- [ ] Whole-screen and crop provenance survives retention and review.
- [ ] Report flag totals count final decisions and remain independent of legacy-key storage.
- [ ] An evaluation set and criteria are written before tuning; benign negatives and positive controls both pass.
- [ ] Existing review/no-cancel semantics are explained; any annotated-correction extension is separately decided.
- [ ] Legacy-key/retention wording matches the active implementation.
- [ ] Partner-phone validation matrix is run, including duplicates, quiet hours and background delivery.
- [ ] Two-device silence/resumption and strict-approval scenarios are observed on phones.
- [ ] Account/server journey scope defines owner, partner and operator permissions before implementation.
- [ ] Silence escalation timing is an explicit decision; the 12-hour option is not silently adopted.
- [ ] Update/reboot continuity and exclusions under strict mode are tried on a phone.
- [ ] Relevant tests and CI pass; phone-only claims remain unverified until those checks actually happen.
- [ ] Batch the verified changes into a release only when requested; this review PR is not a release request.

This is a focused assessment, not a full security audit, a promise of detection accuracy or a finding that every
component is broken. Track implementation against these IDs and update outcomes with dates rather than replacing
this baseline with unsupported “fixed” claims.
