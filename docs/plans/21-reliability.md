# Plan 21: make the app do what its design says, every time (2026-12-02)

**Status:** built 2026-12-02 on branch `plan21-reliability`, not released ([notes](../releases/NEXT.md)). Open: phone checks; 6c's rule; 6d's phone cost; 6f's data. The 2026-12-02 review is the baseline for 3.4.1: [`reviews/2026-12-02/README.md`](../reviews/2026-12-02/README.md) (R1-R17) and
[`DETECTION.md`](../reviews/2026-12-02/DETECTION.md). Claude read the code for every item below at `20a623a`; line
numbers are from that commit.
**Baseline:** app 3.4.1 (code 65), server 2.3.0, `Protocol.LEVEL` 2.
**Who builds it:** written so an implementing agent (Codex) can do each item without re-researching. Items marked
**OWNER** need the owner's answer first; everything else has a default.

---

## How to work on this plan

- **One item = one commit** (`fix(sync): ...`, `fix(server): ...`). Parts can be one PR each (D-043: risky changes go
  through a PR; everything in parts 1-3 counts as risky).
- **Test first.** Every item starts with a JVM test that fails on 3.4.1 (it states the bug), then the fix. Where the
  review left a probe in `docs/reviews/2026-12-02/probes/ReassessmentProbe.kt`, turn that probe around (assert the
  desired behavior) and move it into the normal suite; delete the probe from the review folder in the same commit.
  The probe-runner command is in the review README.
- **No Robolectric here.** App tests are plain JUnit (`app/src/test`). So any decision you need to test goes in a
  **pure class in `app/src/main/java/app/focusfence/dns/`** (no Android types), and the Android file only calls it.
  Add each new `dns/` class to the purity list in `CLAUDE.md` → Purity boundary.
- **Log format is locked** (`LogSchemaTest`, `docs/specs/event-log.md`): new record states, fields and perf counters
  only; never rename or remove. Document every new one in the spec in the same commit.
- **Protocol:** every server change here is **additive** (new optional fields, new query parameters, new response
  fields). The server already ignores unknown JSON keys (`Main.kt:257`); the app reads with `optX` and must fall back
  when a field is missing (old server). So **no `Protocol.LEVEL` bump**. `CompatLevel2Test` must still pass untouched;
  add new cases to it for the old shapes you touch.
- **Public repo:** tests and docs use made-up data. Nothing from an export, screenshot or real partner.
- **Check before every push:** `ANDROID_HOME=$HOME/Android/Sdk JAVA_HOME=/usr/lib/jvm/java-21-openjdk tools/check.sh`
  (docs check, app tests, debug build, lint, server tests).
- **Don't release, tag or deploy.** The owner cuts releases. When a part is done, add its draft notes as
  `docs/releases/NEXT.md` (Changed table + "Check on a phone" table, like `docs/releases/3.4.1.md`) and update
  `docs/HANDOFF.md`.
- Comments explain *why* (match the codebase style). User-visible strings go in `res/values/strings.xml`.

## What the design promises, and where 3.4.1 falls short

| Promise | Broken by | Part |
|---|---|---|
| Every alert reaches the partner, and only once | R9, R8, R1, R3, R7, R6, R16 | 1, 2, 3, 4 |
| The filter stays on unless the owner turned it off | R13, R2, R14 | 1, 5 |
| A gap is never silent, and the app's status is true | R12, R4, R10, R11, R17 (copy) | 1, 3, 4 |
| A flag means something | R5, provenance, NudeNet postprocessing | 6 |
| A release is checked before it ships | R17 (CI), R15, no phone checks since 3.3.0 | 5 |

## Order and releases

| Part | Ships as | Depends on |
|---|---|---|
| 1 Phone: stop losing alerts | app 3.5.0 | nothing |
| 2 Server: email outbox | server 2.4.0 | nothing; deploy before or with app 3.5.0 (part 1 sends alert bursts in several batches, which the old server's email throttle partly drops) |
| 3 Ordering, retries, gaps | server 2.5.0, then app 3.6.0 | 2 (same files) |
| 4 Say what happened | app 3.6.0 + server 2.5.0 | 3 for R6's server field; R4 doesn't depend on 3 |
| 5 Releases and ops | any time | nothing |
| 6 Detection | app 3.7.0+ | 1-4 shipped; export data |

Estimated effort for an agent: part 1 ~1 day, 2 ~1 day, 3 ~2 days, 4 ~1.5 days, 5 ~1 day, 6 ~3 days of build plus
weeks of data.

---

## Part 1. Phone: stop losing alerts and stop lying about health

### 1a. R9: every outgoing alert line is sent

**Where:** `sync/SyncWorker.kt` `serverAlerts` (562-592); server `POST /v1/alerts` (`Main.kt:622`) keeps at most 20
lines per call and signs `lines.take(20)`.
**Now:** scans every activity record after `SyncStore.uploadedSeq`, collects every alert line, posts only
`lines.takeLast(20)`, then sets the cursor to the highest seq scanned. With 21+ pending lines the oldest are never sent.

**Change:**
1. New pure `dns/AlertBatch.kt`:
   ```kotlin
   object AlertBatch {
       data class Item(val seq: Long, val text: String, val important: Boolean)
       /** One POST: its lines, which indices are minor, and the cursor to save once the server accepted it. */
       data class Batch(val lines: List<String>, val minor: Set<Int>, val cursorAfter: Long)
       const val MAX_LINES = 20       // the server's per-call cap (Main.kt /v1/alerts)
       const val MAX_BATCHES = 5      // per sync; the rest waits for the next pass
       fun plan(items: List<Item>, scannedTo: Long, maxLines: Int = MAX_LINES): List<Batch>
   }
   ```
   - Items in seq order. A run of identical `text` with the same `important` collapses into one line
     `"<text> (×N)"`, keeping the run's last seq. Different texts are never merged.
   - Cut into batches of `maxLines`, **oldest first**. Each batch's `cursorAfter` is the seq of its last item, except the
     final batch, whose `cursorAfter` is `scannedTo` (so non-alert records after the last alert are passed too).
   - No items: one empty batch is not returned; the caller just moves the cursor to `scannedTo`.
2. `serverAlerts`: build `items` in the scan (keep the seq of each line), call `AlertBatch.plan`, post at most
   `MAX_BATCHES` batches in order. After each 200, `SyncStore.setCursor(ctx, batch.cursorAfter, lastHash)`. On a
   non-200 or exception, stop (throw as today); the cursor stays at the last accepted batch. If batches remain after
   `MAX_BATCHES`, `Sync.kick(ctx)` so the next pass follows soon.
3. Perf counters: `alert_lines` (sent), `alert_batches`, `alert_collapsed` (lines saved by ×N). Add to the spec.

**Tests (`app/src/test/.../dns/AlertBatchTest.kt`):** 0 items; 1 item; exactly 20; 21 (two batches, first ends at the
20th item's seq, second at `scannedTo`); 45 with `MAX_BATCHES` honoured by the caller logic (test `plan` returns 3);
identical run collapses with count; same text but different `important` doesn't collapse; non-adjacent repeats don't
collapse; minor indices are per batch.
**Done when:** a 25-alert burst on a test phone shows 25 lines (or their ×N forms) on the partner's phone and report.

### 1b. R8: owner notices with the same timestamp all show

**Where:** `SyncWorker.ownerNotices` (311-326), `notifyOwner` (328, notification id `(t % Int.MAX_VALUE)`).
**Now:** `last` moves forward inside the loop, so a second notice with the same `t` is skipped forever; two notices
with the same `t` would also share one notification id.

**Change:**
1. Use `FeedCursor.read(rows, SyncStore.ownerNoticeT(ctx)) { it.optLong("t") }` (judges every row against the starting
   cursor), loop over `read.rows`, save `read.cursor`.
2. `notifyOwner` id: `((t xor text.hashCode().toLong()) % Int.MAX_VALUE).toInt()`; same for the `sealKeys` calls that
   pass `now + i`.

**Test:** `FeedCursorTest` already covers the pure rule; add a case named after this bug: two rows with equal `t`
both returned, cursor equals that `t`. (`ownerNotices` itself is Android code; keep it a one-line call into FeedCursor.)

### 1c. R13: a tunnel reader that dies is noticed and restarted

**Where:** `vpn/DnsVpnService.kt`: `isRunning` (135), `startVpn` (416-529, reader thread started at 522),
`stopVpn` (531-559, sets `isRunning = false` *before* closing the fd), `readLoop` (561-582).
**Now:** on EOF or an IOException while `isRunning` is true, the loop logs `err tun_read` (IOException only) and
returns. `isRunning` stays true, so `VpnKeeper.check` and `Monitor.checkIfFilterMissing` believe the filter is fine
while no DNS is answered.

**Change:**
1. New pure `dns/ReaderExit.kt`:
   ```kotlin
   object ReaderExit {
       enum class Action { IGNORE, FAILED }
       /** [gen] is the reader's own generation, [current] the service's; [running] is isRunning when the loop ended. */
       fun decide(gen: Int, current: Int, running: Boolean): Action =
           if (gen == current && running) Action.FAILED else Action.IGNORE
   }
   ```
2. `DnsVpnService`: `@Volatile private var readerGen = 0`. `startVpn` does `val gen = ++readerGen` and starts
   `readLoop(fd, gen)`. `readLoop` records why it ended (`"eof"` or the exception's simple class name) and, after the
   loop, if `ReaderExit.decide(gen, readerGen, isRunning) == FAILED`, posts to the main thread `onReaderFailed(why)`.
3. `onReaderFailed(why)`: write `svc vpn reader_exit` (detail `why`, `urgent = true`), `Monitor.perf.count("vpn_reader_exit")`,
   call `stopVpn()` (do **not** touch `VpnWanted` or `revoked`: the owner still wants it on), then
   `VpnKeeper.check(this)`, which sees wanted + not running and restarts it (it already logs `revive` and handles a
   refused background start).
4. `dns/Digest`: treat `vpn reader_exit` like `destroyed` (`offFrom(t)`, line 106) so the report shows the gap; the
   partner alert comes from the existing `revive` / `still_off` path, no new alert text.
5. Spec: add `reader_exit` to the `vpn` row and `vpn_reader_exit` to the counters.

**Tests:** `ReaderExitTest`: current generation + running → FAILED; old generation (a restart replaced it) → IGNORE;
not running (owner stopped it, `stopVpn` cleared the flag first) → IGNORE. `DigestTest`: `reader_exit` opens an off
period that `start` closes.
**Phone check:** debug build only: add a hidden Diagnostics action "Close tunnel (test)" behind `BuildConfig.DEBUG`
that closes `tunFd` without `stopVpn`; expect `reader_exit` then `revive` in the log and the filter back within ~5 s.

### 1d. R12: sync status says which part failed

**Where:** `SyncWorker.doWork` (44-98), `partnerSide` (381-420), `serverFeed` (426-460),
`SyncStore.recordResult` (136-147); readers: `AccountabilityFragment.kt:182-194`, `HomeFragment.kt:209,299`,
`DiagnosticsActivity.kt:269-271`.
**Now:** `partnerSide` turns a failed key GET into `null` and carries on; `serverFeed` returns `null` on failure. Neither
sets `error`, so `recordResult(error = null)` marks the whole sync OK.

**Change:**
1. New pure `dns/SyncSteps.kt`: an outcome per step and the summary the UI shows.
   ```kotlin
   object SyncSteps {
       enum class Outcome { OK, WAITING, FAILED }   // WAITING: expected (key not sealed yet), not an error
       data class Step(val name: String, val outcome: Outcome, val detail: String = "", val atMs: Long)
       /** The owner's own server steps decide "Connected"; partner steps are shown per partner and never hide it. */
       fun ownerOk(steps: List<Step>): Boolean
       fun failedPartners(steps: List<Step>): List<String>   // names of partner steps that FAILED
       fun encode(steps: List<Step>): String; fun decode(s: String?): List<Step>
   }
   ```
   Step names: `heartbeat`, `shares`, `alerts`, `report`, and `partner:<seenId>`.
2. `doWork` builds a `MutableList<Step>`. Owner steps: OK or FAILED from the existing try/catch. `partnerSide` returns
   a `Step`: key GET threw/null → FAILED "offline"; key 200 but not ready → WAITING; feed `null` → FAILED "feed
   HTTP <code>" (have `serverFeed` return the code, e.g. a small sealed result instead of `null`); 404 → FAILED
   "link gone"; otherwise OK.
3. `SyncStore.recordSteps(ctx, steps)` stores the encoded list. Keep `recordResult` as is for owner steps only (so
   `lastOk` still means "my phone reached my server"); `error` no longer includes partner errors.
4. UI: `AccountabilityFragment` shows, under each partner report this phone reads, "Can't reach <server> since <time>"
   when its step FAILED. Diagnostics adds `sync_steps`. Home keeps using owner status.

**Tests (`SyncStepsTest`):** owner OK + partner FAILED → `ownerOk` true and that partner listed; owner FAILED →
false; WAITING is not failed; encode/decode round trip and decoding garbage gives an empty list.

**Part 1 release notes (`NEXT.md`) phone checks:** alert burst of 25; tunnel-close test; turn Wi-Fi off on the partner
phone and see its report marked unreachable while the owner's own status stays "Connected".

---

## Part 2. Server: an email counts as sent only when the provider accepted it

### 2a. R1: a durable outbox

**Where:** `server/.../Alerts.kt`: `toPartners` (41-60), `sendLines` (62-68, ignores `notifier.email`'s Boolean and
drops throttled mail), `emailOne` (71), `flushHeld` (75-86, clears `held` and sets `lastFlushDay` *before* sending),
`sweep` (106-130, advances `lastReportMs` before the weekly email). `Email.kt` `Notifier.email` returns true only on
provider success. Sweep runs every 60 s (`Main.kt` thread "sweep").

**Change:**
1. New `server/.../Outbox.kt`:
   ```kotlin
   @Serializable data class MailJob(
       val id: String, val to: String, val subject: String, val html: String,
       val kind: String,             // "alert", "held", "weekly", "notice", "invite"
       val deviceId: String = "", val partnerId: String = "",
       val createdMs: Long, var attempts: Int = 0, var nextTryMs: Long,
       var state: String = "pending", // "pending" | "sent" | "expired"
       var doneMs: Long = 0, var lastError: String = "",
   )
   class Outbox(private val file: File, private val now: () -> Long) {
       fun add(job: MailJob)                          // writeAtomic, under a lock; at most MAX_PENDING pending
       fun due(): List<MailJob>
       fun markSent(id: String); fun markFailed(id: String, error: String)
       fun stats(): Stats                             // pending, oldest pending age, sent/expired in 7 days
   }
   ```
   One file `<data>/outbox.json`, written with the existing temp-file-and-rename pattern (`Store.writeAtomic`; make
   it `internal`). Keep `sent`/`expired` jobs 7 days for the admin page, then drop them. `MAX_PENDING = 500`; when
   full, the oldest pending `alert` job expires first (never `notice`).
   Backoff after a failure: 1 min, 5 min, 30 min, 2 h, then every 2 h; a job pending more than 48 h becomes
   `expired` and the journal logs `email expired kind=<kind> partner=<id8>` (never the address or text).
2. `Alerts`: `sendLines` and the weekly email **add a job** instead of sending, then call `drain()` once so mail still
   goes out at once. `drain()` (also called by every `sweep`) takes due jobs in creation order:
   - `mayEmail(to)` false (rate limit): leave pending, `nextTryMs = now + emailMinIntervalMs`; this is not an attempt.
   - Several due `alert` jobs for the same address and device: send **one** email with all their lines (subject
     "N alerts"), mark all sent on success. This also makes part 1's batches arrive as one email.
   - `notifier.email(...)` true → `markSent`; false/exception → `markFailed`.
3. `flushHeld`: in the same `updateDevice` block that clears `held` and sets `lastFlushDay`, add the job first.
   Because the job is on disk before `held` is cleared, a refused send is retried from the outbox.
4. Weekly report (`sweep`): add the jobs, then set `lastReportMs`. Same reasoning.
5. `emailOne` (removal / new-device notices) uses `kind = "notice"` and stores the address in the job, so it still goes
   after the partner record is deleted.
6. Admin page (`Admin.kt` dashboard): an "Email" row with `Outbox.stats()`: waiting, oldest waiting, sent and expired
   in 7 days. No addresses or text.
7. Docs: `server/README` or `docs/specs/accountability-architecture.md`: "A crash right after the provider accepts a
   message can send it twice. Mail is at least once, never silently dropped."

**Tests (server, `EmailTest.kt` / new `OutboxTest.kt`, with the existing fake notifier made scriptable to return
false N times):** turn around the review probes `failedHeldEmailLosesPendingState` and
`failedWeeklyEmailAdvancesSchedule`; refused send retried after backoff; restart (new `Outbox` on the same file)
keeps pending jobs; throttled job not counted as an attempt; three due alert jobs for one address → one email;
expiry after 48 h; `MAX_PENDING` drops the oldest alert, not a notice; a held line added while the flush job is
pending is not lost.

### 2b. R16: one answer to "can this server send email"

**Where:** `Main.kt:180` sets `Config.emailConfigured` from `RESEND_API_KEY` only; `Admin.kt:353` (email sign-in) and
`Admin.kt:479` (test email) check it; `LiveNotifier.emailAvailable` (`Email.kt`) also counts SMTP.
**Change:** build the `LiveNotifier` before `Config` in `main` and set `emailConfigured = notifier.emailAvailable`.
**Tests:** `AdminTest`: SMTP-only env → email sign-in form shown, test email sends; neither → the existing "isn't set
up" message.

---

## Part 3. Ordering, retries and gaps (server first, then app)

### 3a. R3 (+R8 for good): alerts and owner notices get a sequence number

**Where:** server `Store.AlertEntry` (177), `addAlerts` (335-340), `addOwnerNotice` (360-362), feed
`GET /p/{token}/alerts` (`Main.kt:736-747`, filters `t > after`), heartbeat (`Main.kt:580-606`, filters
`t > req.noticesAfter`); app `serverFeed` (426-460), `SyncStore.Seen.serverAlertT`, `ownerNotices`.
**Now:** ordering is by server time. A later append in an already-read millisecond, or a server clock stepping back,
is skipped for good.

**Server change:**
1. `Device.nextSeq: Long = 1`; `AlertEntry.seq: Long = 0` (0 = stored before this version).
2. `addAlerts` / `addOwnerNotice`: inside `updateDevice`, first give any `seq == 0` entries numbers in list order,
   then stamp each new entry with `nextSeq++`. (One shared counter for alerts and notices is fine.)
3. Feed: new optional query `afterSeq`. When present, filter `seq > afterSeq` instead of `t > after`. Response rows
   (`AlertEntry` already serialized) now carry `seq`. Add to `AlertFeed`: `oldestSeq` (smallest retained seq this
   partner may see) and `lastSeq` (`nextSeq - 1`).
4. Heartbeat: `HeartbeatRequest.noticesAfterSeq: Long? = null`; when set, filter notices by seq. Response notices carry
   `seq`.

**App change:**
1. `FeedCursor`: add `fun <T> readSeq(rows: List<T>, afterSeq: Long, afterT: Long, seq: (T) -> Long, time: (T) -> Long): Read<T>`
   with the switch-over rule: if `afterSeq > 0`, keep rows with `seq > afterSeq`; if `afterSeq == 0` (first read on a
   seq server), keep rows with `time > afterT` (what the phone hasn't seen by the old rule). Cursor = max seq of all
   rows returned (not just kept ones), or `afterSeq` if none. If no row has `seq > 0` (old server), fall back to
   `read(rows, afterT, time)` and leave the seq cursor at 0.
2. `Seen.serverAlertSeq` (prefs key `server_alert_seq`); `serverFeed` sends `afterSeq=` when it is > 0 and always sends
   `after=` (old servers ignore `afterSeq`).
3. `SyncStore.ownerNoticeSeq`; heartbeat sends `noticesAfterSeq` when > 0; `ownerNotices` uses `readSeq`.

**Tests:** turn around `separateAppendsAtSameTimeFallBehindCursor` (server); server: entries without seq get numbers
on the next append, a clock step back still delivers by seq, `afterSeq` absent behaves exactly as today
(`CompatLevel2Test` case); app `FeedCursorTest.readSeq`: switch-over from time, old-server fallback, equal times
different seqs, cursor when nothing new.

### 3b. R7: sending a screenshot twice stores it once

**Where:** app `SyncWorker.serverShares` (135-153) seals the thumbnail again on every attempt with a fresh `t`;
`ShareQueue` (`claim`/`release`/`sent`); server `Store.saveReport` (370-376) never replaces a zero-length slice;
`report.js` renders every shot slice.
**Now:** if the server stored it but the reply was lost, the retry is a second, different-looking slice.

**Change (no new protocol field):**
1. App: seal once. On the first `claim`, if `<id>.sealed` doesn't exist, write it (atomically, temp + rename) with
   `{"t": now, "blob": sealed}`. Every attempt posts exactly that `t`, `from = to = t`, `blob`, and signs as today.
   `sent()` and a key rotation delete `<id>.sealed` (a new key means re-sealing is correct: the old blob can't be read).
   `ShareQueue.enqueue`'s id becomes `"$now-${random 4 hex}"` so two shares in one millisecond can't collide.
2. Server: in `saveReport`, for a zero-length slice, if a stored slice has the same `from`, `to` and `blob`, do nothing
   (still answer 200).
3. `report.js`: after decrypting shots, drop duplicates with the same envelope `t` and `shot_t` (cleans up rows already
   stored twice by 3.4.x).

**Tests:** turn around `zeroLengthSlicesAreNotIdempotent` (same slice twice → one row; different blob, same time →
two rows). App side is file handling on Android; keep the "reuse sealed file" rule in a pure helper
(`dns/ShareSeal.reuse(existingJson: String?, now: Long, seal: () -> String): Pair<Long, String>`) and test that.

### 3c. R10: a feed with missing history says so

**Where:** `Store.ALERTS_KEEP = 100`, `ALERTS_MAX_AGE_MS = 14 d`; feed response; app keeps 50 rows per partner.
**Change:** with 3a's `oldestSeq`: the app treats `afterSeq > 0 && oldestSeq > afterSeq + 1` as "some alerts were
pruned before I read them". Store `Seen.gapSeenMs`, post one `CH_OTHER` notification ("Some older alerts from
<name> are no longer on the server"), and log `svc partner feed_gap` (diag). `report.js` timeline: if the oldest alert
shown has `seq > 1` and is older than the report's start, print "Older alerts are no longer kept on the server" at
the bottom instead of nothing.
**Tests:** pure rule `FeedCursor.gap(afterSeq, oldestSeq)`; server test: prune by count then read with an old
`afterSeq`.

### 3d. R11: screenshots don't push out the weekly summary

**Where:** `Store.saveReport` (370-376), `REPORTS_KEEP = 240` shared by hourly slices and shots.
**Change:** keep summaries (`to > from`) and shots (`to == from`) separately: `SUMMARIES_KEEP = 240`,
`SHOTS_KEEP = 100`, both inside `REPORTS_MAX_AGE_MS`. The data-dir cap (`maxDataBytes`) stays the overall ceiling.
**Test:** turn around `screenshotsConsumeHourlyHistoryCapacity` (168 hourly + 73 shots → 168 hourly kept); 150 shots →
newest 100 kept.

---

## Part 4. Say what actually happened

### 4a. R4: a review card shows where its picture is now

**Where:** `dns/ReviewPolicy.cardScores` stores `q=0/1` and `f=0/1` at capture time (55-68);
`ReviewActivity.kt:~102` reads them; `ShareQueue` files: `<id>.json` (waiting, `send_at` for auto),
`<id>.sending` (claimed), deleted on `sent`.
**Change:**
1. `cardScores` gains `s=<shareId>` when a share was queued (new key; old cards have none). `ScreenCapture` passes the
   id `ShareQueue.enqueue` returns.
2. `ShareQueue.sent` records `shareId → sentMs` in a small prefs ledger (`focusfence_shares`, keep the newest 200).
3. New pure `dns/ShareState.kt`:
   ```kotlin
   enum class State { NOTE_WINDOW, WAITING, SENDING, ON_SERVER, UNKNOWN }
   fun of(fileState: String?, sendAt: Long, sentMs: Long?, now: Long): State
   ```
   `fileState` is `"json"`, `"sending"` or null.
4. `ReviewActivity`: replace the fixed "queued for partners" line with the state: "Sending in 7 min (add a note)",
   "Waiting for a connection", "Sending now", "On your partners' report since 14:02", or for old cards "Delivery
   wasn't recorded on this version". Never "seen" or "read".
**Tests:** `ShareStateTest` for each state; `ReviewPolicyTest`: `s=` round trip, old card without it.

### 4b. R6: email isn't held back for a partner app that can't notify

**Where:** app `serverFeed` (430) sends `d=<deviceId>`; server `markFeedRead` (`Store.kt:354-358`, writes at most
hourly) and `Partner.emailsAlerts` (77) count any recent feed read as "the app delivers".
**Change:**
1. App: the feed GET adds `n=1` when `NotificationManagerCompat.areNotificationsEnabled()` and the `partner_alerts`
   channel's importance isn't `NONE`, else `n=0` (reuse `notificationState`'s check).
2. Server: `PartnerDevice.canNotify: Boolean = true`. `markFeedRead` also takes `n`; it writes immediately when
   `canNotify` changes (otherwise the hourly limit stays). `emailsAlerts` counts only app devices with recent reads
   **and** `canNotify`.
3. `/v1/partners/list` response: per partner device `canNotify`. The owner's Partners screen shows "Sam's app can't
   show notifications, so alerts go by email" or, with no email address, "Sam won't be alerted: notifications are
   off on their phone".
4. Partner's own phone: the Partners screen shows a warning row with a button to Android's notification settings when
   `n` would be 0.
**OWNER:** email fallback is on for everyone with an email address (default). A per-partner "never email me" switch
is not in this plan.
**Tests:** server: feed read with `n=0` → `emailsAlerts` true; `n=1` → false; old app without `n` → treated as `n=1`
(today's behavior, `CompatLevel2Test` case).

### 4c. R17 copy: say what the picture is

Plan 20 removed the extra blur; the thumbnail is shrunk to 48 px. Replace "blurred to 48 px" with "shrunk to 48 px"
(or "a 48-pixel thumbnail") in `README.md:71,93,175`, `docs/site/privacy.html:13,22`, `report.js:238,409`, and the
`ShareQueue` doc comment. Don't claim the picture can't be recognized. Fix `STATE.md`'s release table so it names the
latest release. Add "blurred to 48" to `tools/check_docs.py`'s removed-terms list so it can't come back.

### 4d. Home shows three separate lines

**Where:** `HomeFragment.refreshStatusRows` / `refreshAttention` (around 209-300).
**Change:** three rows, each with its own action: **Filter** (on / off / needs permission / another VPN is active /
restarting), **Screen checks** (running / accessibility off / capture permission missing), **Partners** (connected /
can't reach server since X / a partner report unreachable, from 1d). No new colours: `ui/StatusColors` only.
**Phone check:** each state reachable by hand; screenshots in the PR.

---

## Part 5. Releases and operations

### 5a. R17: CI checks what `check.sh` checks

`.github/workflows/android.yml`: after "Build debug APK" add `./gradlew lint`; extend the model step with
`grep -E "Stored .*assets/classifier/nudenet_320n_f16.tflite" apk-list.txt`. New `tools/check_release.py` (run by
`check.sh` and CI): `versionName` in `app/build.gradle.kts` has a `docs/releases/<version>.md` (minus `-accountable`)
or a `NEXT.md`, and `CHANGELOG.md`'s top entry and `STATE.md`'s "latest" line name the same version. Fails with a
one-line reason.

### 5b. R15: the installer always rolls back on a failed upgrade

`server/deploy/install.sh`: at the top, `command -v curl >/dev/null || command -v wget >/dev/null || die "need curl or wget"`;
`healthy()` returns 1 when neither exists. Replace `systemctl restart "$NAME"` + `if healthy` with
`if systemctl restart "$NAME" && healthy; then ... else rollback ... fi` (`set -e` doesn't fire inside an `if`
condition). Test: new `server/deploy/test_install.sh` that puts stub `systemctl`/`curl` on `PATH` and a temp
`PREFIX`, and checks: restart fails → previous binary back; health fails → rolled back; no curl/wget → refuses
before touching anything. Run it from `check.sh`.

### 5c. R14: measure the relay queue, drop stale work

**Where:** `DnsVpnService` `pool = Executors.newFixedThreadPool(12)` (487) with an unbounded queue;
`pool?.execute { forward(udp, query) }` (~650).
**Change:** stamp each task with `SystemClock.elapsedRealtime()` at submit. In the task, before `forward`, if it waited
over 5 s, skip it and `perf.count("relay_stale")` (the app that asked has already retried or given up). Count
`relay_queue_max` (max queue length seen per perf window, from a `ThreadPoolExecutor` built explicitly) and
`relay_wait_ms_max`. No hard bound yet: decide one from an export with these counters, together with the cell DNS
findings in the export log.
**Test:** pure `dns/RelayAge.stale(submittedMs, nowMs)`.

### 5d. R2: every automatic start goes through the same checks

**Where:** `VpnKeeper.blocked` (43-44: revoked, another VPN, then `prepare`); `HomeFragment.onResume` (~141-145)
and `AutoStartReceiver.onReceive` (17-33) call `VpnService.prepare` directly.
**Change:** new `VpnKeeper.mayAutoStart(ctx, why: AutoWhy): Boolean` with `AutoWhy { OPENED, BOOT, UPDATE }`. All
three check another VPN first, then `prepare`. `OPENED` also respects `VpnWanted.revoked` (opening the app doesn't
undo a deliberate disconnect; the switch stays off). `BOOT`/`UPDATE` keep today's rule: they don't check `revoked`.
Pure part in `dns/VpnRevive`: `fun autoStart(why, wanted, running, revoked, otherVpn): Boolean`, tested; `prepare`
stays last in the Android code.
**OWNER:** should a deliberate external disconnect also survive a reboot? Default: **no change** (reboot still
restarts, as today). If the owner says yes, `BOOT`/`UPDATE` check `revoked` too: one line plus a test.

### 5e. A phone checklist before each release

Extend `docs/partner-phone-test.md` with a "Before a release" section (10-15 min, owner phone + a partner device):
filter off/on from the app; reboot with filter on; install the update over the old version; turn on another VPN app;
deny then grant notifications on the partner phone; trigger 25 alerts; share a screenshot by hand; airplane mode for
20 min then back. Each with the expected log records. Release notes record which were done.

---

## Part 6. Flags that mean something

Nothing in this part changes what partners receive until step 6f's gate passes. Bench rules stand: ordinary public
photos only, never download explicit images.

### 6a. Provenance: which input produced which score

**Where:** `monitor/ScreenCapture.kt`: whole-screen verdict, `regions?.best` (377), body maxima merged with
`ImageRegions.mergeBody` (407-422), `sameFrame` from `ImageHash` (446).
**Change:** `ImageRegions.mergeBody` returns, next to the map, the source of each class's max (`whole`, `r0`-`r2`,
`s0`-`s2`). The `shot` record gets new fields `src_risk` and `src_body` (the source of the headline risk score and
of the body finding that decided). Spec updated. No decision changes.
**Test:** `ImageRegionsTest` source tracking; `LogSchemaTest` new fields.

### 6b. NudeNet postprocessing like the reference

**Where:** `dns/BodyCheck.best(out, anchors)` (84) takes each class's max over all anchors.
**Change:** `BodyCheck.detections(out, anchors)`: per anchor the winning class only, decode boxes, non-max
suppression at IoU 0.45, as `nudenet.py` v3 does; `best` is then built from the kept detections. Keep the old function
as `bestRaw` for the replay tool. Measured gain is small (7 of 467 ordinary candidates in the review), so ship it as
correctness, not as a quality claim.
**Test:** synthetic output tensors: two classes high on one anchor → only the winner; two overlapping boxes → one kept.

### 6c. R5: decide the repeat rule from real answers

**Where:** `dns/FlagPolicy.decide` (57-80): any counting finding in the same app within `RECHECK_WINDOW_MS` confirms a
hold (`repeat`), whether or not it is the same picture.
**Change:** first a replay, no app change: `tools/analyze_logs.py --repeats` lists every `repeat` flag in an export
with its `sameFrame` value, both scores and the owner's review answer. Then the owner picks one, written down here
with the date before coding:
- (a) keep today's rule;
- (b) `repeat` only when `sameFrame == true` (pass `sameFrame` into `decide`);
- (c) `repeat` only when `sameFrame == false` (a new picture is the independent evidence).
Default until decided: (a).

### 6d. Second model, record only

Marqo `nsfw-image-detection-384` (Apache-2.0, ~22 MB ONNX). `tools/convert_marqo_model.py` converts to TFLite (like
`convert_nudenet_model.py`), checks outputs against the ONNX model on 20 ordinary public photos (max abs diff < 1e-3),
and locks preprocessing to the model's published config (384 px, its resize and normalization).
`monitor/Verifier.kt` runs it only on candidates (held, flagged, or body-check match) and writes `ver=<score>` and
`ver_ms` into the `shot` record. It never changes `decide`. Perf counters `ver_runs`, `ver_cpu_us`.
**OWNER:** shipping 22 MB more in the APK. Default: yes, after a debug build shows p95 time and battery on the phone.

### 6e. Labels and a frozen test set

`docs/models.md` gets the label policy (ordinary, suggestive, explicit, can't judge) and the evaluation protocol from
`DETECTION.md` "Evaluation gate", copied in and dated so it can't be moved later. The bench split (by source photo)
is frozen in `.bench/` (local, never committed).

### 6f. Gate before the verifier may hold back a partner alert (fixed now)

From exports on a version with 6d: at least **10 flags with the owner's review answers** (the export log's "enough"
bar). The verifier may suppress a flag only if, on those, it would have dropped **at least half of the "wrong" flags
and none of the "right" ones**. With no "right" answers yet, recall is unknown and it stays record-only. Changing this
gate needs a dated reason written here.

---

## Decisions the owner makes

**LOCKED 2026-12-02:** the owner accepted every default below. Items marked **OWNER**
above are decided as their default; 6c stays today's rule until the replay is read, then comes back to the owner.

| Question | Decision |
|---|---|
| 5d: should a deliberate external disconnect survive a reboot/update? | Reboot still restarts (today's behavior) |
| 4b: email fallback for a partner whose app can't notify | On for anyone with an email address |
| 6c: which repeat rule | Today's rule until the replay is read |
| 6d: 22 MB second model in the APK | Yes, after phone cost is measured |
| One release per part with the phone checklist | Yes |

## Not in this plan

Capture speed per app group (parked), plan 20 part 5 (male chest, bench first), new bars or detection rules, any new
database, account or cloud service.
