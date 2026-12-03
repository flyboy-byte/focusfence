# Reliability and product reassessment — 2026-12-02

**Implementation-owner briefing.** Baseline: `20a623a420d7af7f0750e720b93e06e19d82d8c8` (app 3.4.1).
This is an assessment and opt-in reproduction packet, not a runtime patch or a release recommendation.
Source links are pinned so later fixes do not silently change the evidence. Findings describe this baseline only.

The project has a strong core: DNS-only filtering works independently of a server, decision logic is mostly pure
Kotlin, report encryption is separate from delivery, and the project records its limits. Keep those properties.
The next investment should make accountability dependable and understandable across the phone, server and partner.
More detection rules or administration screens will not compensate for missing, duplicated or ambiguously delivered
alerts.

See [the detection investigation](DETECTION.md) for model alternatives, public-benchmark experiments, competitor
documentation and a staged validation plan for reducing unwanted image alerts.

## Read this first

1. **Prevent silent loss and false success:** R1 email acknowledgement, R8 owner notices, R9 outgoing alert backlog,
   R12 partner-sync status. These have specific code paths, not a general request to rewrite sync.
2. **Make retries and recovery safe:** R2 automatic VPN entry points, R3 feed ordering, R7 screenshot idempotency,
   R13 reader termination, R15 installer rollback.
3. **Make the experience truthful:** R4 delivery status, R6 channel availability, R10/R11 history completeness.
4. **Then improve detection and UI:** R5 sequential evaluation; the product changes below.

Priorities are implementation order, not vulnerability severity. Android effects and production frequency are not
inferred from JVM tests. Sensitive exports and personal feedback were not used as public evidence.

## Evidence map

- **PROBE:** an opt-in synthetic test executed against the repository's production Kotlin classes. A passing probe
  confirms the current behavior, sometimes a defect; it does **not** mean that behavior is desirable.
- **SOURCE:** a complete source path or inconsistent contract was traced; no phone/production reproduction claimed.
- **RISK:** a plausible failure mode requiring fault injection or device verification before a behavioral fix.
- **PROPOSAL:** a design recommendation, not a missing promised feature or an approved product decision.

| ID | Finding | Evidence | First owner |
|---|---|---|---|
| R1 | Email attempts consume pending/schedule state without acceptance | PROBE | Server delivery |
| R2 | Passive Home recovery bypasses the keeper's checks | SOURCE | Android VPN lifecycle |
| R3 | Wall-clock feed cursor misses late equal/earlier timestamps | PROBE | Protocol + sync |
| R4 | Review cards expose saved queue state, not current delivery | SOURCE | Sharing + UI |
| R5 | Same-app repeat is not independent confirmation | PROBE / PROPOSAL | Detection |
| R6 | Feed reads select app delivery without notification capability | PROBE / SOURCE | Partner delivery |
| R7 | Screenshot retry can append duplicate slices | PROBE / SOURCE | Protocol + reports |
| R8 | Owner notices retain the within-batch cursor bug | SOURCE | Android sync |
| R9 | Only the last 20 pending alert lines are sent before advancing past all | SOURCE | Outgoing sync |
| R10 | Bounded feed cannot distinguish complete catch-up from truncation | SOURCE | Protocol + report UI |
| R11 | Screenshots compete with hourly reports for retention | PROBE | Server reports |
| R12 | Partner network failures can still produce a successful sync status | SOURCE | Sync result model |
| R13 | Unexpected reader exit leaves running state set | SOURCE / RISK | VPN lifecycle |
| R14 | Relay executor has an unbounded waiting queue | SOURCE / RISK | DNS performance |
| R15 | Installer can exit before rollback, or skip health verification | SOURCE | Deployment |
| R16 | SMTP capability differs between notifier and admin configuration | SOURCE | Server configuration |
| R17 | Validation gates and public descriptions have drifted | SOURCE | CI + documentation |

## Delivery and recovery findings

### R1 — Email delivery has no durable acceptance boundary

Evidence: [Alerts.kt:63](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Alerts.kt#L63), [Alerts.kt:119](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Alerts.kt#L119), [Email.kt:21](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Email.kt#L21).

`Notifier.email` returns success/failure. `sendLines` ignores that return. `flushHeld` clears pending lines and advances
`lastFlushDay` before attempting delivery, and logs “held sent” before acceptance. A rejected send loses its retry
state. Immediate mail refused by `mayEmail` also has no deferred job. Weekly reports advance `lastReportMs` before
sending; a failed attempt therefore waits for the next report interval. The alert feed remains available: this is
email-delivery loss, not loss of every underlying event.

**Reproduction:** `failedHeldEmailLosesPendingState` and `failedWeeklyEmailAdvancesSchedule` use a notifier returning
false and assert pending-state removal / schedule advancement plus no second attempt on another sweep.

**Implementation:** persistent bounded outbox; explicit accepted, deferred and failed outcomes; backoff and expiry;
stable job identity; acknowledgement only after provider acceptance. Preserve rate limits and quiet hours.
`emailOne` also sends removal/new-device notices: removal jobs must survive deletion of the partner record.

**Acceptance:** provider refusal, timeout, throttle and restart retain retryable work; concurrent new held entries
survive acknowledgement of an older batch; expired jobs have a visible terminal outcome. A crash after provider
acceptance can duplicate email unless the provider supports idempotency: state this limit rather than promise
exactly-once delivery. No new unbounded queue and no message content in operational logs.

### R2 — Automatic VPN entry points disagree

Evidence: [VpnKeeper.kt:43](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/vpn/VpnKeeper.kt#L43), [HomeFragment.kt:141](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/ui/HomeFragment.kt#L141), [AutoStartReceiver.kt:26](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/vpn/AutoStartReceiver.kt#L26).

`VpnKeeper.blocked` checks revocation and another VPN before the side-effectful `VpnService.prepare` call.
`HomeFragment.onResume` directly calls `prepare` when the filter is wanted but not running. `AutoStartReceiver`
also directly prepares. This bypasses the keeper's guard ordering. Actual VPN displacement has not been reproduced
in this audit.

**Constraint:** the handoff explicitly preserves restart after a deliberate external disconnect on reboot/update.
Do not silently change that decision while fixing passive Home recovery. Distinguish explicit user start, passive
foreground recovery and boot/update recovery; centralize the common checks with an event-specific policy.

**Acceptance:** another VPN, missing consent, revocation, restart grace, deliberate off, process death, update and
reboot. Verify adapter call order as well as the pure decision, then test on a physical phone. Preserve DNS-only
routes and the integrity trail.

### R3 — Feed cursors use event time as ordering

Evidence: [FeedCursor.kt:12](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/dns/FeedCursor.kt#L12), [Store.kt:335](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Store.kt#L335), [Main.kt:736](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Main.kt#L736).

The previously fixed within-response bug stays fixed: `FeedCursor` evaluates all rows against the initial cursor.
But the server appends timestamped alerts and the endpoint filters `t > after`. A new append at an already consumed
millisecond is skipped; a backward server-clock step can hide new rows until time catches up.

**Reproduction:** `separateAppendsAtSameTimeFallBehindCursor` covers equal time in a later response and clock rollback.

**Implementation:** persistent monotonic sequence/opaque cursor independent of event time, stable alert identity,
and acknowledgement after handling. Preserve D-041 compatibility. Test restart, overlap, concurrent append, retry
and retention gaps. Removing the comparison alone would create repeat notifications.

### R4 — “Queued” is a historical fact, not a delivery receipt

Evidence: [ReviewPolicy.kt:55](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/dns/ReviewPolicy.kt#L55), [ReviewActivity.kt:102](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/ReviewActivity.kt#L102), [ShareQueue.kt:87](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/ShareQueue.kt#L87).

Review metadata saves `q`/`f` when the card is created; the UI reads those values. It does not resolve current upload
state. The queue already has claim/release handling: build on it rather than replace it with another unrelated queue.

**Proposal:** a stable capture/share ID joins the card to a small delivery ledger: note window, pending upload,
claimed, server accepted, failed/expired. Show each state's next action. Partner receipt/read is a different state
and requires an actual acknowledgement. Review answers must not silently cancel partner evidence.

**Acceptance:** offline beyond the note window, upload retry, process death, manual share, missing/removed partners
and old cards with unknown state. Do not promise “seen” because an HTTP upload returned 200.

### R5 — Repeat/context policy needs sequential evaluation

Evidence: [FlagPolicy.kt:57](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/dns/FlagPolicy.kt#L57), [models.md:38](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/docs/models.md#L38).

The hold records a package and timestamp. The next qualifying finding in that app can confirm it without proving
that it refers to the same image or body region. Rechecking a persistent benign misclassification also repeats the
same error. Text context can flag a risk score even when the body result is NONE. These are current policy choices,
not proof that any particular real flag was wrong.

**Reproduction:** `differentFindingInSameAppConfirmsHold`; `contextCanFlagWithoutBodyFinding`.

**Proposal:** retain input provenance and replay sequences: persistent benign image, unrelated next image, navigation,
context expiry, tier transition, missing body model and lost recheck callback. Measure unwanted partner interruptions,
known catches, time to detection and CPU. The documented static bench excludes second-look and text-context behavior
and does not establish explicit-content recall. Keep D-045's record-only requirement for model candidates.
Do not change thresholds or require image similarity without evaluating the misses that could introduce.

### R6 — “App fetched the feed” does not establish an available notification channel

Evidence: [SyncWorker.kt:425](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L425), [SyncWorker.kt:163](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L163), [Store.kt:77](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Store.kt#L77).

The app includes its device ID in feed reads; the server marks it active and suppresses email for a recent app reader.
Android notification permission/channel state is logged locally but is absent from this channel-selection decision.
Thus background reads can keep email suppressed while notifications are disabled. The report is still accessible.

**Reproduction:** `feedReadSelectsAppWithoutNotificationCapabilityInput` proves the server's choice; the blocked-
notification Android scenario remains a phone test. This is not a claim that an intentional mute should be bypassed.

**Implementation:** distinguish transport activity, notification capability and partner acknowledgement. Make the
chosen delivery channel and disabled-channel warning visible; offer fallback according to an explicit partner
preference. Test multiple devices, denial/revocation, quiet hours and recovery without duplicate buzzing.

### R7 — Screenshot delivery is not idempotent

Evidence: [SyncWorker.kt:134](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L134), [Store.kt:370](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Store.kt#L370), [report.js:525](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/resources/static/report.js#L525).

Every upload attempt gets fresh `from == to == now` and freshly sealed content. `Store.saveReport` never replaces a
zero-length slice. If the server commits but the response is lost, retry appends another slice. `report.js` separates
shot payloads and renders them without share-ID deduplication; it does not repair this at presentation time.

**Reproduction:** `zeroLengthSlicesAreNotIdempotent` appends the same synthetic slice twice and sees two rows. It tests
store semantics, not the HTTP response-loss scenario or Android UI.

**Implementation:** authenticated stable share ID, scoped to sender; identical retries acknowledge existing content;
conflicting payload under an ID is handled explicitly. Test timeout after commit, crash before queue deletion and
concurrent attempts. Preserve end-to-end encryption and the protocol window. Review timestamp-based local filenames
and direct initial writes separately for crash/collision handling.

### R8 — Owner notices still skip equal-time siblings

Evidence: [SyncWorker.kt:312](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L312), [Main.kt:598](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Main.kt#L598).

`ownerNotices` mutates `last` inside the loop, then rejects each following `t <= last`. Two different notices at the
same time lose the second; the next heartbeat asks only for newer notices. Notification IDs also derive solely from
time, so fixing filtering alone still lets equal-time notifications overwrite one another.

**Implementation:** initial-cursor comparison plus aggregation/stable notification identity as an immediate repair;
include owner notices in R3's durable ordering design. Test two equal-time different notices, mixed order, replay,
and persistence after interruption. This is separate from the partner feed, which already uses `FeedCursor`.

### R9 — Outgoing alert backlog is truncated before its cursor is committed

Evidence: [SyncWorker.kt:560](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L560).

`serverAlerts` scans all records after the saved sequence, collects urgent lines, sends only `takeLast(20)`, then
advances to the largest sequence scanned. Earlier pending alerts are never sent on a later pass. This is lossy
truncation, not batching. It can hide a different important event among a burst. Local records/summary reports may
still retain information, so the finding is specifically about alert delivery.

**Implementation:** ordered bounded batches with per-record sequence association; advance only over consumed work.
Decide explicitly how to coalesce old repetitive events while retaining distinct protection/approval events and
surfacing summarized counts. Do not replay a backlog as hundreds of immediate notifications.

**Acceptance:** 21+ eligible events, mixed urgent/nonurgent records, response loss and retry, repeated text at different
sequences, and events appended during upload. Use synthetic status changes, not real exports.

### R10 — Feed truncation is not communicated

Evidence: [Store.kt:390](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Store.kt#L390), [Main.kt:736](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Main.kt#L736).

The server retains at most 100 alert rows and at most 14 days. The endpoint returns only matching retained rows,
without a retained-range/gap indicator. A partner returning after enough events cannot distinguish full catch-up
from missing history. The phone also keeps only 50 recent rows; bounded storage itself is appropriate.

**Implementation:** sequence-range metadata and an explicit “history before this point is unavailable” state, together
with R3. Preserve limits and avoid substituting “no alerts” for an incomplete feed. Test offline catch-up after count
and age pruning, including an entirely empty retained feed. Do not claim a minimum retention duration from an age cap.

### R11 — Screenshot volume shortens summary history

Evidence: [Store.kt:370](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Store.kt#L370).

Hourly summaries and screenshots share `REPORTS_KEEP = 240`. All slices count equally and oldest are dropped.
A burst of screenshots can evict summary hours well before the age limit. This is a mismatch with a consistently
complete weekly view, not a violation of an “at most nine days” upper bound.

**Reproduction:** `screenshotsConsumeHourlyHistoryCapacity` creates 168 hourly slices then 73 shots; only 167 hourly
slices remain. Those are synthetic capacity-test inputs, not phone statistics.

**Implementation:** separate count/byte budgets for summaries and pictures, or expose completeness when pruning.
Test bursty uploads, long offline intervals, storage quotas and a seven-day report. Keep a total disk ceiling.

### R12 — Partner fetch failures can leave sync looking successful

Evidence: [SyncWorker.kt:382](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L382), [SyncWorker.kt:433](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/SyncWorker.kt#L433), [SyncStore.kt:143](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/sync/SyncStore.kt#L143).

`partnerSide` converts a failed key GET into null and continues. `serverFeed` returns null on request failure or
non-200 response. Neither necessarily reaches doWork's error variable; `recordResult(error = null)` updates last-ok
and clears the error. Feed counters exist, but the overall status can still imply success while a partner report
cannot catch up.

**Implementation:** explicit per-step outcomes (success, expected waiting, retryable error, terminal missing link).
Keep owner heartbeat independent from partner errors. Derive UI status from the relevant subsystem, not one shared
last-ok timestamp. Test owner success/partner failure, multiple servers, malformed response and normal key wait.

## Additional engineering findings

### R13 — Unexpected tunnel reader exit can leave “running” set

Evidence: [DnsVpnService.kt:561](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/vpn/DnsVpnService.kt#L561), [VpnKeeper.kt:24](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/vpn/VpnKeeper.kt#L24).

`readLoop` logs an IOException and breaks, or breaks on EOF, without clearing `isRunning` or arranging recovery.
`VpnKeeper` considers a running service healthy enough not to start it. Health monitoring may report degraded/silent
traffic, but does not make reader liveness equivalent to the flag. This source path exists; its production frequency
and Android trigger were not measured.

**Implementation:** a generation-aware terminal callback transitions the current reader to failed/stopped and
schedules permitted recovery. An old reader exiting after an intentional restart must not stop its replacement.
Inject EOF, IOException, intentional stop and rapid restart; verify status, cleanup and exactly one recovery attempt.

### R14 — Relay work can accumulate without a queue bound

Evidence: [DnsVpnService.kt:487](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/vpn/DnsVpnService.kt#L487), [DnsVpnService.kt:650](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/app/src/main/java/app/focusfence/vpn/DnsVpnService.kt#L650).

The relay uses a fixed 12-thread executor with its default unbounded queue; each allowed packet submits work.
During slow upstream responses a sustained arrival rate can accumulate stale queries and memory. The separate
hedge pool is bounded; do not conflate it with this pool. This is a load-test target, not a demonstrated cause of
any reported internet slowdown.

**Implementation:** measure queue depth/wait and oldest work before selecting a limit; use bounded admission and
an explicit overload response compatible with DNS retry semantics. Never block the tunnel reader on relay I/O.
Test a synthetic burst plus slow/dead upstreams and recovery, tracking p95/p99, memory and dropped/expired work.

### R15 — Deployment health and rollback do not cover every failure

Evidence: [install.sh:30](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/deploy/install.sh#L30), [install.sh:111](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/deploy/install.sh#L111).

`install.sh` uses `set -e` and runs `systemctl restart` before the health/rollback conditional. A nonzero restart
exits before that rollback path. Also `healthy()` returns success when neither curl nor wget exists, so the upgrade
can be reported successful without verification. Runtime health failure after a successful restart is handled.

**Implementation:** treat restart failure as a rollback trigger, require a health client (or fail explicitly), and
exercise the script with mocked systemctl/filesystem paths. Test restart failure, bad health, missing client and
failed rollback; retain the previous binary. Binary rollback does not guarantee data-schema rollback—document
compatibility before any future state migration. No host changes were made in this audit.

### R16 — SMTP-only deployments have inconsistent admin email capability

Evidence: [Main.kt:180](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Main.kt#L180), [Email.kt:47](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Email.kt#L47), [Admin.kt:353](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/kotlin/app/focusfence/server/Admin.kt#L353).

`main` sets `Config.emailConfigured` from the Resend key only. `LiveNotifier.emailAvailable` also recognizes SMTP.
Admin email sign-in and the test-email action gate on Config, so SMTP-only configuration can deliver ordinary mail
while admin declares email unavailable.

**Implementation:** compute capability once from the same notifier/config validation. Test Resend-only, SMTP-only,
neither configured and provider failure. Authenticator/login-link access is a separate path, not evidence that
SMTP admin email works.

### R17 — Checks and descriptions no longer fully match the release

Evidence: [android.yml:28](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/.github/workflows/android.yml#L28), [check.sh:7](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/tools/check.sh#L7), [HANDOFF.md:13](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/docs/HANDOFF.md#L13), [report.js:409](https://github.com/flyboy-byte/focusfence/blob/20a623a420d7af7f0750e720b93e06e19d82d8c8/server/src/main/resources/static/report.js#L409).

- The handoff records multiple unverified releases; plan 15's reason for parking emulator coverage assumes two-phone
  verification before releases. Revisit that premise, not merely the number of unit tests.
- `tools/check.sh` runs lint; Android CI does not. A PR can pass that workflow without the local lint gate.
- The workflow checks the first model is stored uncompressed but not the body detector asset, which also uses openFd.
- STATE's opening names 3.4.1 while its release table names 3.3.0. Partner report copy and privacy copy still describe
  blur although the current thumbnail implementation removed the extra blur. The removed-term checker passes.

**Implementation:** release metadata consistency checks; both asset loadability checks; align CI with the intended
lint gate; keep a small Android integration suite for the untested lifecycle boundaries. Repair current public copy
with the related behavior change. Do not publish an assertion that small images can never be recognizable: a size
limit is an enforceable technical property; recognition is not established by that unit test.

## Make the product easier to trust

These are proposals, not new requirements or approvals to implement parked features.

| Surface | Primary question | Concrete improvement | Completion evidence |
|---|---|---|---|
| Home | Is protection working? | Separate filter health, permissions, delivery health and explicit action needed | Phone off/on/update/revoke states show the correct action |
| Checks | Why this finding, and what next? | Plain reason, note-window countdown, delivery state; scores expandable | Review, local-only and sent examples cannot be mistaken for each other |
| Partners | Who sees whom, and can alerts reach them? | Relationship direction, key-ready status, channel health, last successful fetch | Two phones plus browser; denied notifications and missing key are understandable |
| Report | What needs attention and how complete is this view? | Group repeated incidents, show gaps and recovery, retain underlying evidence | Offline/retry/retention scenarios do not look like an uneventful complete period |
| Admin | Is the service delivering? | Backlog age, failed/expired jobs, mail capability, storage headroom, restore check | Synthetic outage drill and restore in isolated storage |

Keep standalone filtering usable without server setup. Preserve optional capture. Do not introduce mandatory
accounts, cloud inference, a new UI framework or a database migration simply to address these findings.

Build on existing `AlertGroup` and partner quiet-hour preferences: coalescing repeated incidents should preserve
records and distinct urgent changes. Lack of a heartbeat is an unknown-connectivity state, not proof of removal.
A longer silence window alone does not fix delivery reliability. Do not silently change that product decision.

## Suggested implementation batches

1. **Server delivery correctness:** R1 and R16, persistent queue + failure-injection tests; PR under D-043.
2. **Phone recovery and alert completeness:** R2, R8, R9, R12, R13. Separate small commits; phone lifecycle tests.
3. **Protocol and storage:** R3, R7, R10, R11; versioned compatibility tests, server-first deployment when approved.
4. **Trustworthy UI and quality:** R4, R6, R5, R17; sequential detection evaluation and two-phone acceptance.
5. **Operational hardening:** R14 load tests and R15 deployment drills; backup restore evidence before wider onboarding.

Extract focused components as those changes touch them: delivery outbox, feed consumer, VPN recovery coordinator,
and detection decision/provenance. Keep policy in pure Kotlin and Android I/O in adapters. A rewrite is unnecessary.

Each batch needs: a regression that fails on the baseline, the smallest behavioral fix, a restart/failure case,
updated affected specs, and a stated phone-verification level. Do not stack releases merely because CI is green.

## Reproduce and interpret this packet

From the repository root, using the normal JDK/Gradle setup:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew -p server \
  -I "$PWD/docs/reviews/2026-12-02/probe.init.gradle" \
  test --tests app.focusfence.server.ReassessmentProbe
```

The init script includes `probes/` only for this invocation. Ordinary CI/test builds do not compile these historical
probes. They intentionally assert the audited baseline's behavior; once a fix lands, the corresponding probe should
fail. Convert it to an opposite, desired-behavior regression in the normal test suite as part of that fix. Do not
weaken a production regression to keep a historical probe green.

Eight probes use synthetic inputs, temporary flat-file stores and a fake notifier. They make no service calls and
use no images, exports or real identities. Run the normal suite without the init script to restore the regular test
source set. Android call ordering, actual provider delivery, browser rendering, VPN behavior and VPS deployment were
not exercised by these probes.

See [VALIDATION.md](VALIDATION.md) for checks actually run and remaining limits. This is not a full security audit,
model accuracy certification or evidence of a production outage. Security-sensitive investigation follows SECURITY.md
separately; this public packet contains reliability findings and synthetic policy demonstrations.
