package app.focusfence.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.focusfence.PartnerReportActivity
import app.focusfence.R
import app.focusfence.data.EventLog
import app.focusfence.dns.SyncSteps
import app.focusfence.dns.AlertGroup
import app.focusfence.dns.AlertPrefs
import app.focusfence.dns.LogEvents
import app.focusfence.dns.B64
import app.focusfence.dns.Digest
import app.focusfence.dns.LogJson
import app.focusfence.dns.AlertBatch
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Everything that leaves the phone for accountability, in one periodic job
 * (WorkManager: batched with other apps' work, no wakeups of our own):
 *
 *  1. **This phone, watched**: heartbeat (and seal the report key to partner devices that need it), alert lines,
 *     the sealed report. Silence is the server's signal that the app is gone.
 *  2. **Reports this user sees** (plan 13): for each, this device's copy of the report key until it has the current
 *     one, and the alert feed, notified by this partner's own choices.
 *
 * Runs every 15 min (WorkManager's floor) and is kicked immediately when a
 * protection change is logged ([Sync.kick]).
 */
class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        EventLog.init(ctx)
        // Before anything else, with or without a server: a filter that was killed and didn't come back (plan 19).
        app.focusfence.monitor.Monitor.checkIfFilterMissing(ctx)
        // A service killed with the screen off is only looked at again if something looks (dns/A11yGrace).
        app.focusfence.monitor.Monitor.checkIntegrityAsync(ctx)
        if (!SyncStore.hasWork(ctx)) return Result.success()
        val cpu0 = android.os.Debug.threadCpuTimeNanos()
        val wall0 = android.os.SystemClock.elapsedRealtime()
        // Plan 28: a move this phone asked for, finished here if its screen is closed; then the reports the old phone followed.
        if (PhoneMover.hasWork(ctx)) {
            runCatching { PhoneMover.poll(ctx) }.onFailure { logStepError("move", it) }
            runCatching { PhoneMover.follow(ctx) }.onFailure { logStepError("move", it) }
        }
        // Periodic and kicked runs can overlap; uploads must not interleave.
        synchronized(LOCK) {
            EventLog.init(ctx)
            runCatching { EventLog.flushBlocking() }
            val now = System.currentTimeMillis()
            // A phone that joined someone's report before 3.0.1 isn't on the server itself yet (two kinds of phone: on a
            // server or not). Daily at most, so a refusal doesn't knock on every sync.
            if (SyncStore.deviceId(ctx) == null && now - SyncStore.partnerEnrollTriedMs(ctx) > 86_400_000) {
                SyncStore.setPartnerEnrollTriedMs(ctx, now)
                runCatching { Accountability.enrollAsPartner(ctx) }.onFailure { logStepError("enroll", it) }
            }
            val api = Api(SyncStore.serverUrl(ctx))
            var error: String? = null
            var heartbeat = false
            val steps = ArrayList<SyncSteps.Step>()
            if (SyncStore.deviceId(ctx) != null) {
                // Independent steps: a server that predates D-023 (no /v1/reports) must not also stop the heartbeat,
                // or partners would get a false "phone went silent".
                for ((name, step) in listOf<Pair<String, () -> Unit>>(
                    "heartbeat" to { heartbeat = heartbeat(ctx, api, now) },
                    // Shares before alerts: an automatic share logs its partner alert once uploaded, and that alert
                    // should go in this same pass.
                    "shares" to { serverShares(ctx, api) },
                    "alerts" to {
                        EventLog.flushBlocking()
                        serverAlerts(ctx, api, System.currentTimeMillis())
                    },
                    "report" to { serverReport(ctx, api, now) },
                )) {
                    val stepCpu0 = android.os.Debug.threadCpuTimeNanos()
                    try {
                        step()
                        steps += SyncSteps.Step(name, SyncSteps.Outcome.OK, atMs = now)
                    } catch (e: Exception) {
                        error = error ?: "server: ${e.javaClass.simpleName}: ${e.message}"
                        steps += SyncSteps.Step(name, SyncSteps.Outcome.FAILED, e.javaClass.simpleName, now)
                        logStepError(name, e)
                    }
                    // 2026-12-21: sync is about half of the app's CPU; this says which step it goes to.
                    app.focusfence.monitor.Monitor.perf.count("sync_cpu_${name}_us", (android.os.Debug.threadCpuTimeNanos() - stepCpu0) / 1000)
                }
            }
            val partnerCpu0 = android.os.Debug.threadCpuTimeNanos()
            for (seen in SyncStore.seen(ctx)) {
                // Partner failures are kept per report: they don't make this phone's own connection look broken.
                try {
                    partnerSide(ctx, seen, now)?.let { steps += it }
                } catch (e: Exception) {
                    steps += SyncSteps.Step(SyncSteps.partnerName(seen.id), SyncSteps.Outcome.FAILED, e.javaClass.simpleName, now)
                    logStepError("seen", e)
                }
            }
            app.focusfence.monitor.Monitor.perf.count("sync_cpu_partners_us", (android.os.Debug.threadCpuTimeNanos() - partnerCpu0) / 1000)
            SyncStore.recordResult(ctx, now, error, heartbeat)
            SyncStore.recordSteps(ctx, steps)
            app.focusfence.monitor.Monitor.perf.count("sync")
            if (error != null || SyncSteps.failedPartners(steps).isNotEmpty()) app.focusfence.monitor.Monitor.perf.count("sync_fail")
            app.focusfence.monitor.Monitor.perf.count("sync_cpu_us", (android.os.Debug.threadCpuTimeNanos() - cpu0) / 1000)
            app.focusfence.monitor.Monitor.perf.count("sync_ms", android.os.SystemClock.elapsedRealtime() - wall0)
            notificationState(ctx)
        }
        // Failures are recorded and retried on the next period; WorkManager's
        // exponential backoff would only delay the next heartbeat further.
        return Result.success()
    }

    // ---- server path ---------------------------------------------------------

    /** Owner-chosen blurred screenshots (Phase 2 level B), each sealed like a report and sent as its own slice. */
    private fun serverShares(ctx: Context, api: Api) {
        val deviceId = SyncStore.deviceId(ctx) ?: return
        var failure: Exception? = null
        for (due in ShareQueue.due(ctx, System.currentTimeMillis()).take(5)) {
            val f = ShareQueue.claim(ctx, due) ?: continue
            try {
                val key = SyncStore.reportKey(ctx)
                val sealed = ShareQueue.sealed(f, app.focusfence.dns.ReportSeal.keyId(key)) {
                    app.focusfence.dns.ReportSeal.seal(key, f.readBytes(), deviceId)
                }
                val now = System.currentTimeMillis()
                val reportTime = sealed.t
                val blob = sealed.blob
                val r = api.post("/v1/reports", JSONObject().apply {
                    put("deviceId", deviceId); put("t", now); put("from", reportTime); put("to", reportTime); put("blob", blob)
                    put("signature", DeviceKey.sign("report|$deviceId|$now|$reportTime|$reportTime|${sha256(blob)}".toByteArray()))
                })
                if (r.code != 200) throw IllegalStateException("share HTTP ${r.code}")
            } catch (e: Exception) {
                ShareQueue.release(ctx, f)
                if (failure == null) failure = e
                continue
            }
            ShareQueue.sent(ctx, f)
        }
        failure?.let { throw it }
    }

    /** A failed sync step goes into the diag log (it used to reach only Settings' "last error"). */
    private fun logStepError(step: String, e: Throwable) =
        EventLog.errorOnce("sync", step, "${e.javaClass.simpleName}: ${e.message}".take(200))

    /**
     * Whether partner notifications can show at all, logged when it changes: an alert "that never came" is often a
     * category the person switched off in Android's settings.
     */
    private fun notificationState(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val parts = listOf(CHANNEL, CH_OTHER, CH_HELD, CH_YOURS).map { id -> "$id=${nm.getNotificationChannel(id)?.importance ?: "none"}" }
        val state = "enabled=${nm.areNotificationsEnabled()}," + parts.joinToString(",")
        val p = ctx.getSharedPreferences("focusfence_sync_diag", Context.MODE_PRIVATE)
        if (p.getString("notify_state", null) == state) return
        p.edit().putString("notify_state", state).apply()
        EventLog.diag(LogEvents.service(System.currentTimeMillis(), "notify", "channels", state))
    }

    /** Same encoding as the server's `Integrity.sha256`: base64url, no padding. */
    private fun heartbeat(ctx: Context, api: Api, now: Long): Boolean {
        val deviceId = SyncStore.deviceId(ctx) ?: return false
        val seq = SyncStore.uploadedSeq(ctx)
        val gap = gapAccount(ctx, now)
        val r = api.post("/v1/heartbeat", JSONObject().apply {
            put("deviceId", deviceId)
            put("t", now)
            put("lastSeq", seq)
            put("signature", DeviceKey.sign("heartbeat|$deviceId|$now|$seq".toByteArray()))
            put("noticesAfter", SyncStore.ownerNoticeT(ctx))
            SyncStore.ownerNoticeSeq(ctx).takeIf { it > 0 }?.let { put("noticesAfterSeq", it) }
            put("replies", true)
            put("keyId", app.focusfence.dns.ReportSeal.keyId(SyncStore.reportKey(ctx)))
            // After a long gap, the phone's own account of it for partners ("no internet; protection stayed on").
            if (gap != null) {
                put("gap", gap)
                put("gapSignature", DeviceKey.sign("gap|$deviceId|$now|${sha256(gap)}".toByteArray()))
            }
        })
        if (r.code == 404 && r.body?.optBoolean("moved") == true) {
            // Plan 28: another phone took this one's place, from here or with a partner's approval.
            val by = r.body.optString("by").take(40)
            val label = r.body.optString("label").take(40)
            PhoneMover.movedAway(ctx, label, byPartner = by.isNotEmpty())
            notifyOwner(ctx, now, ctx.getString(R.string.mv_moved_title, label),
                if (by.isEmpty()) ctx.getString(R.string.mv_moved_body) else ctx.getString(R.string.mv_moved_by, by))
            throw IllegalStateException(ctx.getString(R.string.mv_moved_title, label))
        }
        if (r.code == 404 && r.body?.optString("error") == "unknown device") {
            // The server no longer knows this phone (reset, or the operator removed it). Forget the enrollment so the
            // Partners screen opens the Server card to reconnect, instead of failing here at every sync.
            SyncStore.clearEnrollment(ctx)
            EventLog.activity(LogEvents.service(now, "partner", "server_forgot", null), urgent = true)
            throw IllegalStateException(ctx.getString(R.string.acc_server_forgot))
        }
        if (r.code != 200) throw IllegalStateException("heartbeat HTTP ${r.code}")
        ownerNotices(ctx, r.body?.optJSONArray("notices"))
        PhoneMover.saveStoppable(ctx, r.body?.optJSONObject("move"))
        unlockAnswer(ctx, r.body?.optJSONObject("unlock"), now)
        if (r.body?.optBoolean("rotateKey") == true) {
            // A partner left or dropped a device: a new key now, sealed to everyone left at the next check-in (at once).
            SyncStore.rotateReportKey(ctx)
            EventLog.activity(LogEvents.service(now, "partner", "key_rotated", null), urgent = true)
            Sync.kick(ctx)
        } else sealKeys(ctx, api, r.body?.optJSONArray("seal"), now)
        groupPairs(ctx, api, r.body?.optJSONArray("groupPairs"), now)
        // While an invite is open, check in every minute for 30 minutes after making it, so a joiner waits under one.
        // A group being joined does the same for every member, so the keys go round within minutes.
        if (r.body?.optBoolean("groupsBusy") == true ||
            (r.body?.optInt("invitesOpen") ?: 0) > 0 && now - SyncStore.inviteMadeMs(ctx) < INVITE_FAST_MS) {
            app.focusfence.monitor.Monitor.perf.count("invite_poll")
            Sync.kickAfter(ctx, "invite_${now / 60_000}", 60_000)
        }
        return true
    }

    /**
     * Plan 13: partner devices waiting for this phone's report key. Each gets it sealed to its own public key, so the
     * server relays only ciphertext. A partner's first device means they just joined; a later one, that they added a
     * phone or browser. Both are logged and shown: who can read this phone's report is never a silent change.
     */
    private fun sealKeys(ctx: Context, api: Api, arr: org.json.JSONArray?, now: Long) {
        if (arr == null || arr.length() == 0) return
        val deviceId = SyncStore.deviceId(ctx) ?: return
        val key = SyncStore.reportKey(ctx)
        val keyId = app.focusfence.dns.ReportSeal.keyId(key)
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val pdev = t.optString("deviceId").takeIf { it.isNotEmpty() } ?: continue
            val pub = runCatching { app.focusfence.dns.Ecies.publicKeyFromSpki(B64.decode(t.optString("publicKeySpki"))) }.getOrNull()
                ?: continue.also { EventLog.diag(LogEvents.error(now, "seal", "bad_key", pdev.take(8))) }
            val name = t.optString("name").take(40).ifEmpty { "A partner" }
            val keyHash = sha256(java.util.Base64.getEncoder().encodeToString(pub.encoded))
            val pins = sealPins(ctx)
            val verdict = app.focusfence.dns.SealPins.check(pins, pdev, keyHash)
            if (verdict == app.focusfence.dns.SealPins.Verdict.CHANGED) { keyRefused(ctx, pdev, keyHash, name, now); continue }
            val sealed = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(app.focusfence.dns.Ecies.encrypt(key.toByteArray(), pub, app.focusfence.dns.Ecies.INFO_KEY))
            val r = api.post("/v1/seal", JSONObject().apply {
                put("deviceId", deviceId); put("t", now); put("partnerDeviceId", pdev); put("keyId", keyId); put("sealed", sealed)
                put("signature", DeviceKey.sign("seal|$deviceId|$now|$pdev|$keyId|${sha256(sealed)}".toByteArray()))
            })
            if (r.code != 200) { EventLog.diag(LogEvents.error(now, "seal", "http_${r.code}", pdev.take(8))); continue }
            app.focusfence.monitor.Monitor.perf.count("sealed")
            val label = t.optString("label").take(40)
            sealPrefs(ctx).edit().putStringSet("sealed_devices", app.focusfence.dns.SealPins.add(pins, pdev, keyHash)).apply()
            // Sealed again after a key change: only a device never sealed to before is news.
            if (verdict == app.focusfence.dns.SealPins.Verdict.KNOWN || PhoneMover.knew(ctx, pdev)) continue
            val group = t.optString("groupName")
            if (t.optBoolean("firstDevice") && group.isNotEmpty()) {
                // The group's own notice ("Sam joined Tuesday group") already told the person; this records the key going over.
                EventLog.activity(LogEvents.service(now, "partner", "partner_joined", "$name ($group)"), urgent = true)
            } else if (t.optBoolean("firstDevice")) {
                EventLog.activity(LogEvents.service(now, "partner", "partner_joined", name), urgent = true)
                notifyOwner(ctx, now + i, ctx.getString(R.string.owner_joined_title, name), ctx.getString(R.string.owner_joined_text, name))
            } else {
                EventLog.activity(LogEvents.service(now, "partner", "device_added", "$name: $label"), urgent = true)
                notifyOwner(ctx, now + i, ctx.getString(R.string.owner_device_title, name), ctx.getString(R.string.owner_device_text, name, label))
            }
        }
    }

    /**
     * Plan 14: reports a group lets this phone read. For each, this phone makes a key of its own and sends the public
     * half; that member's phone seals its report key to it, exactly as for a partner who joined by invite.
     */
    private fun groupPairs(ctx: Context, api: Api, arr: org.json.JSONArray?, now: Long) {
        if (arr == null || arr.length() == 0) return
        val deviceId = SyncStore.deviceId(ctx) ?: return
        val label = android.os.Build.MODEL?.take(40).orEmpty().ifEmpty { "Phone" }
        for (i in 0 until arr.length()) {
            val g = arr.optJSONObject(i) ?: continue
            val owner = g.optString("ownerDeviceId"); val pid = g.optString("partnerId"); val token = g.optString("token")
            if (owner.isEmpty() || pid.isEmpty() || token.isEmpty()) continue
            val key = PartnerKey.create()
            val r = api.post("/v1/groups/key", JSONObject().apply {
                put("deviceId", deviceId); put("t", now); put("ownerDeviceId", owner); put("partnerId", pid)
                put("publicKeySpki", key.publicSpkiB64); put("label", label)
                put("signature", DeviceKey.sign("group_key|$deviceId|$now|$owner|$pid|${sha256(key.publicSpkiB64)}".toByteArray()))
            })
            val pdev = r.body?.optString("deviceId").orEmpty()
            if (r.code != 200 || pdev.isEmpty()) { EventLog.diag(LogEvents.error(now, "group", "key_http_${r.code}", pid.take(8))); continue }
            val name = g.optString("name").take(40).ifEmpty { "A member" }
            val group = g.optString("groupName").take(40)
            SyncStore.saveSeen(ctx, SyncStore.Seen(id = pid, server = SyncStore.serverUrl(ctx).trimEnd('/'), token = token, deviceId = pdev,
                wrappedKey = key.wrapped, owner = name, addedMs = now, group = group))
            EventLog.activity(LogEvents.service(now, "partner", "group_pair", "$name ($group)"), urgent = true)
        }
    }

    /**
     * Plan 12 §3: the owner's ask-a-partner request as the server has it. A fresh answer is logged and notified; while
     * it's still waiting, check again in a minute (at most 15 minutes, then it lapses).
     */
    private fun unlockAnswer(ctx: Context, o: org.json.JSONObject?, now: Long) {
        if (o == null) return
        val a = app.focusfence.data.ApprovalStore.Ask(o.optString("id"), o.optString("action"), o.optString("state"),
            o.optString("by").take(40), o.optLong("askedMs"), o.optLong("decidedMs"))
        if (a.id.isEmpty()) return
        val before = app.focusfence.data.ApprovalStore.save(ctx, a)
        val action = app.focusfence.dns.GuardPolicy.Action.fromKey(a.action) ?: return
        val fresh = before == null || before.id != a.id || before.state != a.state
        if (fresh && (a.state == app.focusfence.dns.UnlockAsk.APPROVED || a.state == app.focusfence.dns.UnlockAsk.DENIED)) {
            val approved = a.state == app.focusfence.dns.UnlockAsk.APPROVED
            EventLog.activity(LogEvents.service(now, "strict", if (approved) "partner_approved" else "partner_denied",
                "${action.name.lowercase()} by=${a.by}"), urgent = true)
            notifyOwner(ctx, a.decidedMs, ctx.getString(R.string.ask_answer_title), app.focusfence.dns.UnlockAsk.answerLine(a.by, approved, action))
        }
        if (a.state == app.focusfence.dns.UnlockAsk.PENDING) {
            app.focusfence.monitor.Monitor.perf.count("ask_poll") // the extra once-a-minute syncs while an ask waits
            Sync.kickAfter(ctx, "unlock_${now / 60_000}", 60_000)
        }
    }

    /** Plan 12: what the server says the owner should know (a partner left). Logged, and one notification each. */
    private fun ownerNotices(ctx: Context, arr: org.json.JSONArray?) {
        if (arr == null) return
        // Every row is judged against the cursor the read started from: two notices can carry the same time.
        val rows = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("text").isNotBlank() }
        val read = app.focusfence.dns.FeedCursor.readSeq(rows, SyncStore.ownerNoticeSeq(ctx), SyncStore.ownerNoticeT(ctx), 0,
            { it.optLong("seq") }, { it.optLong("t") })
        for (n in read.rows) {
            val t = n.optLong("t")
            val text = n.optString("text").take(300)
            val kind = n.optString("kind")
            if (kind == app.focusfence.dns.Replies.NOTICE_KIND) {
                // One bad reply must not stop every later check-in: log it and move past it.
                runCatching { partnerReply(ctx, t, text, n) }
                    .onFailure { EventLog.diag(LogEvents.error(t, "reply", "receive", "${it.javaClass.simpleName}: ${it.message}")) }
                continue
            }
            val state = when (kind) { "device" -> "device_removed"; "group_joined" -> "group_member_joined"; "group_left" -> "group_member_left"; "group_renamed" -> "group_renamed"; "move" -> "move_approved"; else -> "partner_left" }
            EventLog.activity(LogEvents.service(t, "partner", state, text), urgent = true)
            notifyOwner(ctx, t, ctx.getString(R.string.owner_notice_title), text)
        }
        SyncStore.setOwnerNoticeT(ctx, maxOf(SyncStore.ownerNoticeT(ctx), read.rows.maxOfOrNull { it.optLong("t") } ?: 0))
        SyncStore.setOwnerNoticeSeq(ctx, read.cursor)
    }

    /**
     * Plan 22 step 3: a partner's reply. The note was sealed in their browser with the report key they hold, which is
     * this phone's current key or, just after a rotation, the one before. Logged without the note: logs can be exported.
     */
    private fun partnerReply(ctx: Context, t: Long, text: String, n: JSONObject) {
        val about = n.optString("about").takeIf { app.focusfence.dns.Replies.aboutOk(it) }.orEmpty()
        val sealed = n.optString("note")
        val deviceId = SyncStore.deviceId(ctx).orEmpty()
        val note = if (sealed.isEmpty()) null else listOfNotNull(SyncStore.reportKey(ctx), SyncStore.previousReportKey(ctx)).firstNotNullOfOrNull { k ->
            app.focusfence.dns.ReportSeal.openReply(k, sealed, deviceId)?.toString(Charsets.UTF_8)
        }?.replace(Regex("[\\p{Cntrl}&&[^\n]]"), " ")?.trim()?.take(app.focusfence.dns.Replies.NOTE_MAX)
        app.focusfence.data.ReplyStore.add(ctx, app.focusfence.data.ReplyStore.Reply(t, text, about, note, noteLost = sealed.isNotEmpty() && note == null))
        EventLog.activity(LogEvents.service(t, "partner", "reply", null))
        notifyOwner(ctx, t, text, note ?: ctx.getString(if (about.startsWith("goal:")) R.string.reply_notify_goal else R.string.reply_notify_plain),
            if (about.startsWith("goal:")) app.focusfence.GoalsActivity::class.java else app.focusfence.AccountabilityActivity::class.java)
    }

    private fun notifyOwner(ctx: Context, t: Long, title: String, text: String,
                            target: Class<*> = app.focusfence.AccountabilityActivity::class.java) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        channels(ctx, nm)
        val open = PendingIntent.getActivity(
            ctx, 0x0e1f + target.name.hashCode() % 64, Intent(ctx, target),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm.notify(
            // Time and text: two notices of the same millisecond must not replace each other.
            ((t xor text.hashCode().toLong()) % Int.MAX_VALUE).toInt(),
            NotificationCompat.Builder(ctx, CH_YOURS)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                // Spelled out as a button too: not everyone knows a notification can be tapped.
                .addAction(R.drawable.ic_shield, ctx.getString(R.string.partner_open_report), open)
                .setAutoCancel(true)
                .build(),
        )
    }

    /** [GapAccount] for the time since the last check-in that got through, if that was long ago. */
    private fun gapAccount(ctx: Context, now: Long): String? {
        val from = SyncStore.lastHeartbeat(ctx)
        if (from <= 0 || now - from < app.focusfence.dns.GapAccount.MIN_GAP_MS) return null
        return runCatching {
            val g = app.focusfence.dns.GapAccount(from)
            EventLog.scan(EventLog.Channel.ACTIVITY, sinceT = from) { line ->
                if (line.contains("\"type\":\"svc\"") || line.contains("\"type\":\"integ\"")) LogJson.decode(line)?.let(g::addActivity)
                else g.addActivity(mapOf("t" to LogJson.peekT(line), "seq" to EventLog.seqOf(line))) // sequence only, no decode
                true
            }
            EventLog.scan(EventLog.Channel.DIAG, sinceT = from) { line ->
                if (line.contains("\"type\":\"net\"")) LogJson.decode(line)?.let(g::addNet)
                else if (line.contains("\"power_save\":true")) LogJson.decode(line)?.let(g::addBattery)
                true
            }
            g.describe(now)
        }.getOrNull()
    }

    // ---- reports this user sees ----------------------------------------------

    private fun sealPrefs(ctx: Context) = ctx.getSharedPreferences("focusfence_sync_diag", Context.MODE_PRIVATE)

    /** The partner devices this phone has sealed its report key to, with their keys ([app.focusfence.dns.SealPins]). */
    private fun sealPins(ctx: Context): Set<String> = sealPrefs(ctx).getStringSet("sealed_devices", emptySet()).orEmpty()

    /** The server gave a known device another key: nothing was sealed. Told once per key, not at every check-in. */
    private fun keyRefused(ctx: Context, pdev: String, keyHash: String, name: String, now: Long) {
        val p = sealPrefs(ctx)
        if (p.getString("refused_key", null) == "$pdev:$keyHash") return
        p.edit().putString("refused_key", "$pdev:$keyHash").apply()
        EventLog.activity(LogEvents.service(now, "partner", "key_refused", name), urgent = true)
        notifyOwner(ctx, now, ctx.getString(R.string.owner_key_title, name), ctx.getString(R.string.owner_key_text, name))
    }

    /** One report this phone reads: fetches its key and alerts, and says how that went. Null when it was forgotten. */
    private fun partnerSide(ctx: Context, start: SyncStore.Seen, now: Long): SyncSteps.Step? {
        var s = start
        val api = Api(s.server)
        // This device's copy of the report key: until it arrives (the owner's phone seals it at its next check-in), and
        // whenever the owner starts a new one.
        val k = runCatching { api.get("/p/${s.token}/key?d=${s.deviceId}") }.getOrNull()
        when {
            k == null -> Unit
            // A group pair goes when someone leaves the group, and the group said so: forget it rather than show it as gone.
            k.code == 404 && s.group.isNotEmpty() -> { SyncStore.removeSeen(ctx, s); EventLog.diag(LogEvents.service(now, "partner", "group_pair_gone", s.owner.take(40))); return null }
            k.code == 404 -> if (!s.linkGone) { s = s.copy(linkGone = true); EventLog.diag(LogEvents.service(now, "partner", "link_gone", s.owner.take(40))) }
            k.code == 200 && k.body?.optBoolean("ready") == true && k.body.optString("keyId") != s.keyId -> {
                val key = runCatching { PartnerKey.open(s.wrappedKey, k.body.optString("sealed")) }
                    .onFailure { EventLog.diag(LogEvents.error(now, "seen", "open_key", it.javaClass.simpleName)) }.getOrNull()
                if (key != null) {
                    if (s.reportKey.isEmpty()) {
                        EventLog.activity(LogEvents.service(now, "partner", "report_ready", s.owner.take(40)), urgent = true)
                        notify(ctx, s, ctx.getString(R.string.seen_ready, s.owner), CH_OTHER)
                    }
                    s = s.copy(reportKey = key, keyId = k.body.optString("keyId"), linkGone = false)
                }
            }
            k.code == 200 && s.reportKey.isEmpty() && now - s.addedMs < INVITE_FAST_MS -> {
                app.focusfence.monitor.Monitor.perf.count("key_poll")
                Sync.kickAfter(ctx, "key_${now / 60_000}", 60_000)
            }
        }
        var failed: String? = when {
            k == null -> "offline"
            k.code != 200 && k.code != 404 -> "key HTTP ${k.code}"
            else -> null
        }
        if (!s.linkGone && s.reportKey.isNotEmpty()) {
            val feed = serverFeed(s, now)
            if (feed.failed != null) failed = feed.failed
            else if (feed.gone) s = s.copy(linkGone = true)
            else {
                s = feed.seen.copy(lastFetchMs = now)
                // Plan 12: important and housekeeping alerts in their own notification categories, so each can be set apart.
                if (feed.important.isNotEmpty()) notifyGrouped(ctx, s, feed.important, now)
                if (feed.other.isNotEmpty()) notify(ctx, s, feed.other.joinToString("\n"), CH_OTHER)
                s = flushHeld(ctx, s, now, feed.prefs)
            }
        }
        if (s != start) SyncStore.saveSeen(ctx, s)
        val outcome = when {
            failed != null || s.linkGone -> SyncSteps.Outcome.FAILED
            s.reportKey.isEmpty() -> SyncSteps.Outcome.WAITING
            else -> SyncSteps.Outcome.OK
        }
        return SyncSteps.Step(SyncSteps.partnerName(s.id), outcome, failed ?: if (s.linkGone) "link gone" else "", now)
    }

    /** One read of a report's alert feed: the report moved on, what to notify now (by category), and their choices. */
    private class Feed(val seen: SyncStore.Seen, val important: List<String>, val other: List<String>, val prefs: AlertPrefs.Prefs, val gone: Boolean = false, val failed: String? = null)

    /** New lines from the feed (/p/{token}/alerts). [Feed.failed] when the server doesn't answer: tried next time. */
    private fun serverFeed(start: SyncStore.Seen, now: Long): Feed {
        val perf = app.focusfence.monitor.Monitor.perf
        perf.count("feed_read")
        // `d` tells the server this device's app reads the feed, so this partner's alerts stop going by email too.
        val r = runCatching { Api(start.server).get("/p/${start.token}/alerts?after=${start.serverAlertT}&d=${start.deviceId}" +
            (if (start.serverAlertSeq > 0) "&afterSeq=${start.serverAlertSeq}" else "") +
            // Plan 21: whether this app can actually buzz; the server keeps emailing a partner whose app can't.
            "&n=${if (canNotify(applicationContext)) 1 else 0}") }.getOrNull()
        val arr = r?.body?.optJSONArray("alerts")
        if (r?.code == 404) { perf.count("feed_gone"); EventLog.diag(LogEvents.service(now, "partner", "link_gone", start.owner.take(40))); return Feed(start, emptyList(), emptyList(), AlertPrefs.Prefs(), gone = true) }
        if (r == null || r.code != 200 || arr == null) {
            perf.count("feed_fail")
            return Feed(start, emptyList(), emptyList(), AlertPrefs.Prefs(), failed = if (r == null) "offline" else "feed HTTP ${r.code}")
        }
        var w = start
        val lines = ArrayList<String>()
        // Plan 12 §5: this partner's own choices, in this phone's time zone (absent from an older server: everything).
        val prefs = feedPrefs(r.body)
        val hour = AlertPrefs.hour(prefs, now)
        logFeedPrefs(start, prefs)
        val other = ArrayList<String>()
        val rows = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optString("text").isNotBlank() }
        val read = app.focusfence.dns.FeedCursor.readSeq(rows, start.serverAlertSeq, start.serverAlertT, r.body?.optLong("lastSeq") ?: 0,
            { it.optLong("seq") }, { it.optLong("t") })
        if (app.focusfence.dns.FeedCursor.gap(start.serverAlertSeq, r.body?.optLong("oldestSeq") ?: 0)) {
            // Said once per hole: the cursor moves past it below.
            EventLog.diag(LogEvents.service(now, "partner", "feed_gap", start.owner.take(40)))
            notify(applicationContext, start, applicationContext.getString(R.string.partner_feed_gap, start.owner), CH_OTHER)
        }
        for (a in read.rows) {
            val t = a.optLong("t")
            val text = a.optString("text")
            // The first read after an update can return two weeks of history: keep it, but only notify what's recent.
            perf.count("feed_new")
            // Why a partner's phone did or didn't show an alert: counted by route (feed_now / _other / _held / _skip).
            if (start.serverAlertT > 0 || now - t < FIRST_FEED_NOTIFY_MS) when (AlertPrefs.route(prefs, a.optBoolean("important", true), hour).also {
                perf.count(when (it) { AlertPrefs.Route.NOW -> if (a.optBoolean("important", true)) "feed_now" else "feed_other"; AlertPrefs.Route.HOLD -> "feed_held"; AlertPrefs.Route.SKIP -> "feed_skip" })
            }) {
                AlertPrefs.Route.NOW -> if (a.optBoolean("important", true)) lines += text else other += text
                AlertPrefs.Route.HOLD -> w = w.copy(held = (w.held.lines().filter { it.isNotBlank() } + "$t\t${text.replace('\n', ' ').replace('\t', ' ')}").takeLast(50).joinToString("\n"))
                AlertPrefs.Route.SKIP -> Unit
            }
            val line = "$t\t${text.replace('\n', ' ').replace('\t', ' ')}"
            w = w.copy(alerts = (w.alerts.lines().filter { it.isNotBlank() } + line).takeLast(50).joinToString("\n"))
        }
        val newest = maxOf(start.serverAlertT, read.rows.maxOfOrNull { it.optLong("t") } ?: 0)
        return Feed(w.copy(serverAlertT = newest, serverAlertSeq = read.cursor,
            online = r.body.optBoolean("online", true), lastSeenMs = r.body.optLong("lastSeenMs")), lines, other, prefs)
    }

    private fun feedPrefs(body: org.json.JSONObject?) = AlertPrefs.Prefs(
        AlertPrefs.Level.fromKey(body?.optString("level")), body?.optBoolean("quiet") == true, java.time.ZoneId.systemDefault().id,
        AlertPrefs.hourOr(body?.optInt("quietFrom", -1), AlertPrefs.QUIET_FROM_HOUR), AlertPrefs.hourOr(body?.optInt("quietTo", -1), AlertPrefs.QUIET_TO_HOUR),
    )

    /** A partner's own alert choices, logged when they change, so "I didn't get it" can be checked against them. */
    private fun logFeedPrefs(w: SyncStore.Seen, p: AlertPrefs.Prefs) {
        val ctx = applicationContext
        val v = "level=${p.level.key},quiet=${if (p.quiet) "${p.quietFrom}-${p.quietTo}" else "off"}"
        val sp = ctx.getSharedPreferences("focusfence_sync_diag", Context.MODE_PRIVATE)
        val key = "feed_prefs_" + w.id.take(16)
        if (sp.getString(key, null) == v) return
        sp.edit().putString(key, v).apply()
        EventLog.diag(LogEvents.service(System.currentTimeMillis(), "partner", "feed_prefs", "${w.owner.take(40)}: $v"))
    }

    /** Plan 12 §5: held alerts go out as one notification at 7 this phone's time, never inside quiet hours. */
    private fun flushHeld(ctx: Context, w: SyncStore.Seen, now: Long, prefs: AlertPrefs.Prefs): SyncStore.Seen {
        val held = w.held.lines().filter { it.isNotBlank() }
        if (held.isEmpty()) return w
        val day = AlertPrefs.day(prefs, now)
        if (!AlertPrefs.flushDue(prefs, AlertPrefs.hour(prefs, now), day, w.heldDay, true)) return w
        app.focusfence.monitor.Monitor.perf.count("feed_flush")
        notify(ctx, w, ctx.resources.getQuantityString(R.plurals.partner_held_title, held.size, held.size) + "\n" + held.joinToString("\n") { it.substringAfter('\t') }, CH_HELD)
        return w.copy(held = "", heldDay = day)
    }

    /**
     * Partner notifications come in four categories, so people can give each its own sound and Do Not Disturb
     * behaviour in Android's settings. [CHANNEL] keeps its old id, so settings made for "Partner alerts" carry over.
     */
    private fun channels(ctx: Context, nm: NotificationManager) = createChannels(ctx, nm)

    /** Important alerts about one person: runs of them share a notification and buzz once an hour ([AlertGroup]). */
    private fun notifyGrouped(ctx: Context, w: SyncStore.Seen, new: List<String>, now: Long) {
        val sp = ctx.getSharedPreferences("focusfence_alert_group", Context.MODE_PRIVATE)
        val shown = "shown_" + w.id
        val sounded = "sounded_" + w.id
        val post = AlertGroup.post(AlertGroup.decode(sp.getString(shown, null)), new, sp.getLong(sounded, 0), now)
        sp.edit().putString(shown, AlertGroup.encode(post.lines)).putLong(sounded, post.soundedAt).apply()
        if (!post.sound) app.focusfence.monitor.Monitor.perf.count("feed_grouped")
        // Newest first: the collapsed notification shows the first line.
        val body = post.lines.asReversed().joinToString("\n") { it.text }
        val text = if (post.lines.size > 1) ctx.getString(R.string.partner_alerts_recent, post.lines.size) + "\n" + body else body
        notify(ctx, w, text, silent = !post.sound)
    }

    private fun notify(ctx: Context, w: SyncStore.Seen, text: String, channel: String = CHANNEL, silent: Boolean = false) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        channels(ctx, nm)
        val open = PendingIntent.getActivity(
            ctx, w.id.hashCode(),
            Intent(ctx, PartnerReportActivity::class.java).putExtra(PartnerReportActivity.EXTRA_SEEN, w.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm.notify(
            // One notification per partner per category: an "other" one never replaces an important one.
            w.id.hashCode() + listOf(CHANNEL, CH_OTHER, CH_HELD).indexOf(channel).coerceAtLeast(0),
            NotificationCompat.Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(ctx.getString(R.string.partner_alert_title, w.owner))
                .setContentText(text.lineSequence().first())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setSilent(silent)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        private val LOCK = Any()

        /**
         * Before the owner clears the logs (2026-12-13, no wait any more): whatever partners haven't had yet goes up
         * first, the alerts and the summary so far, and that summary is closed so the next one can't replace it with
         * the emptier log. Best effort: offline, the clear still happens and partners are told when it reconnects.
         */
        fun sendBeforeClear(ctx: Context) {
            if (SyncStore.deviceId(ctx) == null) return
            synchronized(LOCK) {
                EventLog.init(ctx)
                runCatching { EventLog.flushBlocking() }
                val api = Api(SyncStore.serverUrl(ctx))
                val now = System.currentTimeMillis()
                runCatching { serverAlerts(ctx, api, now) }
                runCatching { serverReport(ctx, api, now) }.onSuccess { SyncStore.setLastReportMs(ctx, now) }
            }
        }

        /**
         * D-023: the partner's report is a [Digest] sealed with this phone's report key ([ReportSeal]); the server stores
         * ciphertext and the partner's browser opens it. Hourly slices, merged by the report page, so each run reads at
         * most an hour of log (the first one reads up to a week).
         */
        internal fun serverReport(ctx: Context, api: Api, now: Long) {
            val deviceId = SyncStore.deviceId(ctx) ?: return
            // Delivery (2026-11-25): the open slice (from the last closed one to now) goes up at every sync, about every
            // 15 min, and the server replaces the previous upload of it (same `from`). It closes after REPORT_EVERY_MS, so
            // partners see data minutes old while the server still keeps one slice an hour.
            val last = SyncStore.lastReportMs(ctx)
            val from = if (last > 0) last else now - 7 * 24 * 3_600_000L
            // A filter that has been off since before this slice leaves no record in it; the keeper's state says so.
            val d = Digest(from, startsOff = app.focusfence.vpn.VpnWanted.reviveState(ctx).offSince in 1..from)
            // Start where the last closed slice ended, not at the top of an 8 MB file: this runs every 15 minutes and
            // was three quarters of the sync's CPU (2026-12-27).
            val afterSeq = if (last > 0) SyncStore.reportAfterSeq(ctx) else 0L
            var seen = afterSeq
            var next = -1L
            EventLog.scan(EventLog.Channel.ACTIVITY, afterSeq = if (afterSeq > 0) afterSeq else -1, sinceT = from) { line ->
                val t = LogJson.peekT(line)
                EventLog.seqOf(line)?.let { seq ->
                    // The next slice starts at [now]: everything before the first record that late can be skipped then.
                    if (next < 0 && t != null && t >= now) next = seq - 1
                    if (seq > seen) seen = seq
                }
                if (t != null && t >= from) LogJson.decode(line)?.let(d::add)
                true
            }
            // Plan 23: the owner's goals ride along in the sealed report, never in an alert (their words are private).
            val digest = d.build(now).toMutableMap().apply {
                val goals = app.focusfence.data.GoalStore.all(ctx)
                if (goals.isNotEmpty()) put("goals", app.focusfence.dns.Goals.reportLines(goals, app.focusfence.data.GoalStore.today()))
                // Plan 24: what this phone checks, so a partner reads "words only, by choice" instead of guessing from silence.
                put("checks", listOfNotNull("filter".takeIf { app.focusfence.vpn.DnsVpnService.isRunning },
                    "shots".takeIf { app.focusfence.data.MonitorSettings.screenshotsEnabled(ctx) },
                    "words".takeIf { app.focusfence.data.MonitorSettings.textEnabled(ctx) }).joinToString(","))
                // Apps installed this week, and readable names for every app in the slice: partners see "Instagram",
                // not com.instagram.android. Same sealed report, so only partners can read them.
                val installs = runCatching { app.focusfence.monitor.AppInstalls.recent(ctx, now) }.getOrDefault(emptyList())
                put("new_apps", app.focusfence.dns.AppWeek.installLines(installs))
                val pkgs = Digest.parsePairs(this["apps_min"] as? String).map { it.first }
                put("app_names", app.focusfence.dns.AppWeek.names(
                    pkgs.associateWith { UiUtilLabel.of(ctx, it) } + installs.associate { it.pkg to it.label }))
            }
            val blob = app.focusfence.dns.ReportSeal.seal(SyncStore.reportKey(ctx), LogJson.encode(digest).toByteArray(), deviceId)
            val r = api.post("/v1/reports", JSONObject().apply {
                put("deviceId", deviceId)
                put("t", now)
                put("from", from)
                put("to", now)
                put("blob", blob)
                put("signature", DeviceKey.sign("report|$deviceId|$now|$from|$now|${sha256(blob)}".toByteArray()))
            })
            if (r.code != 200) throw IllegalStateException("report HTTP ${r.code} ${r.body?.optString("error")}")
            if (last <= 0 || now - last >= REPORT_EVERY_MS) SyncStore.setLastReportMs(ctx, now, if (next >= 0) next else seen)
        }


        private fun createChannels(ctx: Context, nm: NotificationManager) {
            fun ch(id: String, name: Int, desc: Int, importance: Int) =
                NotificationChannel(id, ctx.getString(name), importance).apply { description = ctx.getString(desc) }
            nm.createNotificationChannels(listOf(
                ch(CHANNEL, R.string.partner_channel_name, R.string.partner_channel_desc, NotificationManager.IMPORTANCE_HIGH),
                ch(CH_OTHER, R.string.partner_other_channel, R.string.partner_other_channel_desc, NotificationManager.IMPORTANCE_DEFAULT),
                ch(CH_HELD, R.string.partner_held_channel, R.string.partner_held_channel_desc, NotificationManager.IMPORTANCE_DEFAULT),
                ch(CH_YOURS, R.string.partner_yours_channel, R.string.partner_yours_channel_desc, NotificationManager.IMPORTANCE_HIGH),
            ))
        }

        /** Plan 29: an alert only this phone sees, on the real alert channel, so a partner knows they'd hear one. */
        fun testAlert(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            createChannels(ctx, nm)
            nm.notify(TEST_ID, NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(ctx.getString(R.string.ph_test_title))
                .setContentText(ctx.getString(R.string.ph_test_body))
                .setStyle(NotificationCompat.BigTextStyle().bigText(ctx.getString(R.string.ph_test_body)))
                .setAutoCancel(true)
                .build())
        }

        private const val TEST_ID = 0x7E57

        /** Whether partner alerts can show: notifications on for the app and its partner category. */
        fun canNotify(ctx: Context): Boolean {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
            return nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

        /**
         * Pushes pending alert lines to the server now, on the caller's thread. For uninstall protection: Android's
         * "Deactivate & uninstall" removes the app seconds after admin is turned off, so waiting for the next sync
         * would mean partners only ever learn from the "phone went silent" alert hours later.
         */
        fun pushAlertsNow(ctx: Context) {
            if (SyncStore.deviceId(ctx) == null) return
            synchronized(LOCK) {
                EventLog.init(ctx)
                runCatching { EventLog.flushBlocking() }
                runCatching { serverAlerts(ctx, Api(SyncStore.serverUrl(ctx)), System.currentTimeMillis()) }
            }
        }

        /**
         * D-023: the server never receives activity records. Protection changes go up as their alert text only (the same
         * [Digest.alertText] lines app partners get: "Filter turned off", never a site), and the server emails them.
         */
        internal fun serverAlerts(ctx: Context, api: Api, now: Long) {
            val deviceId = SyncStore.deviceId(ctx) ?: return
            val perf = app.focusfence.monitor.Monitor.perf
            var remaining = AlertBatch.MAX_BATCHES
            SyncStore.pendingAlert(ctx, deviceId)?.let { pending ->
                // Re-commit before sending in case an earlier SharedPreferences disk write failed.
                SyncStore.stageAlert(ctx, deviceId, pending)
                sendAlert(ctx, api, deviceId, pending, now)
                remaining--
            }
            val after = SyncStore.uploadedSeq(ctx)
            val items = ArrayList<AlertBatch.Item>()
            var maxSeq = after
            EventLog.scan(EventLog.Channel.ACTIVITY, afterSeq = after) { line ->
                val seq = EventLog.seqOf(line) ?: return@scan true
                if (seq <= after) return@scan true
                if (seq > maxSeq) maxSeq = seq
                if (line.contains("\"type\":\"integ\"") || line.contains("\"type\":\"svc\"")) {
                    LogJson.decode(line)?.let { f ->
                        Digest.urgentText(f)?.let { items += AlertBatch.Item(seq, it, AlertPrefs.isImportant(f)) }
                    }
                }
                true
            }
            val batches = AlertBatch.plan(items, maxSeq)
            if (batches.isEmpty()) {
                if (maxSeq != after) SyncStore.setCursor(ctx, maxSeq, SyncStore.lastHash(ctx))
                return
            }
            perf.count("alert_collapsed", (items.size - batches.sumOf { it.lines.size }).toLong())
            val sending = batches.take(remaining)
            for (batch in sending) {
                SyncStore.stageAlert(ctx, deviceId, batch)
                sendAlert(ctx, api, deviceId, batch, now)
            }
            if (batches.size > sending.size) Sync.kick(ctx)
        }

        private fun sendAlert(ctx: Context, api: Api, deviceId: String, batch: AlertBatch.Batch, now: Long) {
            val body = JSONObject().apply {
                put("deviceId", deviceId)
                put("t", now)
                put("lines", org.json.JSONArray(batch.lines))
                put("minor", org.json.JSONArray(batch.minor.sorted()))
            }
            body.put("cursor", batch.cursorAfter)
            body.put("signature", DeviceKey.sign("alert_batch|$deviceId|$now|${sha256(AlertBatch.payload(batch))}".toByteArray()))
            var response = api.post("/v1/alert-batches", body)
            // Only a confirmed older server can fall back to the legacy endpoint.
            if (response.code == 404 && response.serverLevel == 2) {
                body.remove("cursor")
                val legacyHash = sha256(batch.lines.joinToString("\n"))
                body.put("signature", DeviceKey.sign("alerts|$deviceId|$now|$legacyHash".toByteArray()))
                response = api.post("/v1/alerts", body)
            }
            if (response.code != 200) throw IllegalStateException("alerts HTTP ${response.code} ${response.body?.optString("error")}")
            SyncStore.acceptAlert(ctx, deviceId, batch.cursorAfter)
            app.focusfence.monitor.Monitor.perf.count("alert_batches")
            app.focusfence.monitor.Monitor.perf.count("alert_lines", batch.lines.size.toLong())
        }

        internal fun sha256(s: String): String =
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))
        private const val CHANNEL = "partner_alerts"
        private const val CH_OTHER = "partner_other"
        private const val CH_HELD = "partner_held"
        private const val CH_YOURS = "partner_yours"
        /** How long a sealed report slice stays open (D-023); it is re-sent at every sync until then. */
        const val REPORT_EVERY_MS = 3_600_000L
        /** Plan 13: how long after an invite (or a join) the phone checks every minute, so nobody waits long for the key. */
        const val INVITE_FAST_MS = 30 * 60_000L
        private const val FIRST_FEED_NOTIFY_MS = 2 * 3_600_000L
    }
}

/** Scheduling for [SyncWorker]. */
object Sync {
    private const val PERIODIC = "focusfence_sync"
    private const val NOW = "focusfence_sync_now"

    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (!SyncStore.hasWork(context)) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        wm.enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(constraints).build(),
        )
    }

    /** Run soon (protection changed, or the user just set something up). */
    fun kick(context: Context) {
        if (!SyncStore.hasWork(context)) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(constraints).build(),
        )
    }

    /** A run at [delayMs] from now, for a queued automatic share (D-037); one per share so none waits for another. */
    fun kickAfter(context: Context, id: String, delayMs: Long) {
        if (!SyncStore.hasWork(context)) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            "focusfence_share_$id", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(constraints).setInitialDelay(delayMs, TimeUnit.MILLISECONDS).build(),
        )
    }

    /** From screen-on: catch up if the periodic job has been held back (Doze). */
    fun kickIfDue(context: Context) {
        if (System.currentTimeMillis() - SyncStore.lastOk(context) > 20 * 60_000L) kick(context)
    }
}

/** An app's name from Android, or its package when it's gone. */
private object UiUtilLabel {
    fun of(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}
