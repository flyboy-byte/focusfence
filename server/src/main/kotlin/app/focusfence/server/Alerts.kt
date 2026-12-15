package app.focusfence.server

import kotlinx.coroutines.sync.withLock
import app.focusfence.dns.AlertBatch
import app.focusfence.dns.AlertPrefs
import app.focusfence.dns.Digest
import app.focusfence.dns.LogJson

/**
 * Turns the phone's alert lines into partner notifications. Which records count as an alert is decided by the phone's
 * own [Digest.alertText]. Every line goes into the device's feed, which partners' apps read and notify on; a partner
 * whose app doesn't read it ([Store.Partner.emailsAlerts]) gets email instead, following their own alert choices.
 */
class Alerts(private val store: Store, private val notifier: Notifier, private val cfg: Config) {
    /**
     * The service journal (journalctl -u ffbackend): what partners were sent, held or not sent, by short ids and counts
     * only. Never a name, address or alert text: the operator reads this, and D-023 keeps them out of reports.
     */
    private val journal = org.slf4j.LoggerFactory.getLogger("ff.partners")


    fun link(p: Store.Partner) = "${cfg.publicUrl}/p/${p.token}"

    /** Backstop against using us to flood an inbox: a minimum gap and a daily cap per address. */
    private val sent = java.util.concurrent.ConcurrentHashMap<String, MutableList<Long>>()
    /** And a ceiling on the whole server, so many addresses can't add up to a flood. */
    private val global = RateLimiter(cfg.emailGlobalDailyCap, 24 * 3_600_000L, cfg.now)
    private fun mayEmail(address: String): Boolean {
        val now = cfg.now()
        val list = sent.computeIfAbsent(address.lowercase()) { ArrayList() }
        synchronized(list) {
            list.removeAll { now - it > 24 * 3_600_000L }
            if (list.isNotEmpty() && now - list.last() < cfg.emailMinIntervalMs) return false
            if (list.size >= cfg.emailDailyCap) return false
            if (!global.allow("all")) return false
            list += now
            return true
        }
    }

    /**
     * [minor] holds the indices of housekeeping lines ([app.focusfence.dns.AlertPrefs.isImportant] false): a partner who
     * chose fewer alerts gets those in the daily message, or not at all (plan 12 §5).
     */
    suspend fun toPartners(device: Store.Device, subject: String, lines: List<String>, minor: Set<Int> = emptySet()) {
        if (lines.isEmpty()) return
        val now = cfg.now()
        // Partners' apps poll this (/p/{token}/alerts) and apply their own choices; email goes out below.
        store.addAlerts(device.id, lines, now, minor)
        val entries = lines.mapIndexed { i, line -> Store.AlertEntry(now, line, important = i !in minor) }
        for (partner in device.partners) {
            if (!partner.ready || !partner.emailsAlerts(now)) continue
            val prefs = partner.prefs()
            val hour = AlertPrefs.hour(prefs, now)
            val routed = entries.groupBy { AlertPrefs.route(prefs, it.important, hour) }
            val hold = routed[AlertPrefs.Route.HOLD].orEmpty()
            if (hold.isNotEmpty()) store.updateDevice(device.id) { d ->
                d.partners.firstOrNull { it.id == partner.id }?.let { it.held = (it.held + hold).takeLast(HELD_KEEP) }
            }
            val sendNow = routed[AlertPrefs.Route.NOW].orEmpty()
            if (sendNow.isNotEmpty()) queue(device.id, partner, subject, sendNow, "alert")
            journal.info("alert dev={} partner={} now={} held={} skipped={}", device.id.take(8), partner.id.take(8),
                sendNow.size, hold.size, lines.size - sendNow.size - hold.size)
        }
        drain()
    }

    enum class Receipt { ACCEPTED, CONFLICT, UNKNOWN_DEVICE }

    /**
     * Record the feed and its delivery work in one device write. A retry can resume moving staged mail
     * into the outbox, where its deterministic IDs survive a crash between the two file writes.
     */
    suspend fun receiveBatch(deviceId: String, batch: AlertBatch.Batch, fingerprint: String): Receipt {
        val result = synchronized(store.lock(deviceId)) {
            val device = store.device(deviceId) ?: return Receipt.UNKNOWN_DEVICE
            if (batch.cursorAfter == device.alertCursor && fingerprint != device.alertFingerprint) {
                return Receipt.CONFLICT
            }
            val now = cfg.now()
            moveStagedMail(device, now)
            if (batch.cursorAfter <= device.alertCursor) return@synchronized Receipt.ACCEPTED

            val entries = batch.lines.mapIndexedNotNull { i, line ->
                line.filterNot { it.isISOControl() }.take(300).takeIf { it.isNotBlank() }
                    ?.let { Store.AlertEntry(now, it, important = i !in batch.minor) }
            }
            if (entries.isNotEmpty()) {
                store.appendAlertEntries(device, entries.map { it.text }, now,
                    entries.indices.filter { !entries[it].important }.toSet())
                device.stagedAlertMail = device.partners.filter { it.ready && it.emailsAlerts(now) }.mapNotNull { partner ->
                    val prefs = partner.prefs()
                    val hour = AlertPrefs.hour(prefs, now)
                    val routed = entries.groupBy { AlertPrefs.route(prefs, it.important, hour) }
                    partner.held = (partner.held + routed[AlertPrefs.Route.HOLD].orEmpty()).takeLast(HELD_KEEP)
                    val immediate = routed[AlertPrefs.Route.NOW].orEmpty()
                    if (immediate.isEmpty()) null else mailJob(device.id, partner, "protection changed", immediate, "alert",
                        id = "alert:${device.id}:${if (device.moves > 0) "m${device.moves}:" else ""}${batch.cursorAfter}:${partner.id}")
                }
            }
            device.alertCursor = batch.cursorAfter
            device.alertFingerprint = fingerprint
            store.saveDevice(device)
            moveStagedMail(device, now)
            Receipt.ACCEPTED
        }
        drain()
        return result
    }

    /** Called with the device lock. Leave staged mail on disk until its outbox write succeeded. */
    private fun moveStagedMail(device: Store.Device, now: Long) {
        if (device.stagedAlertMail.isEmpty()) return
        device.stagedAlertMail.filter { now - it.createdMs <= Outbox.EXPIRE_MS }.forEach(store.outbox::addOnce)
        device.stagedAlertMail = emptyList()
        store.saveDevice(device)
    }

    /** Puts one message for [p] in the outbox; [drain] sends it. */
    private fun queue(deviceId: String, p: Store.Partner, subject: String, entries: List<Store.AlertEntry>, kind: String) {
        store.outbox.add(mailJob(deviceId, p, subject, entries, kind))
    }

    private fun mailJob(deviceId: String, p: Store.Partner, subject: String, entries: List<Store.AlertEntry>, kind: String,
                        id: String = java.util.UUID.randomUUID().toString()): Outbox.MailJob {
        val lines = entries.map { it.text }
        val minor = entries.indices.filterTo(mutableSetOf()) { !entries[it].important }
        return Outbox.MailJob(id = id, to = p.email, subject = subject, lines = lines, kind = kind, link = link(p),
            deviceId = deviceId, partnerId = p.id, createdMs = cfg.now(), minor = minor)
    }

    private fun html(subject: String, lines: List<String>, link: String) = "<p>${Web.esc(subject)}</p><ul>" +
        lines.joinToString("") { "<li>${Web.esc(it)}</li>" } +
        "</ul><p><a href=\"$link\">Open the report</a>. It opens in a browser you joined from, or offers to add this one.</p>"

    /**
     * Sends what is due. Alerts waiting for the same partner go as one message, so a burst (a phone coming back with a
     * backlog) isn't cut down by the per-address limit. A job leaves the outbox's pending state only on acceptance.
     */
    suspend fun drain() = store.outbox.sending.withLock {
        for (job in store.outbox.tidy(cfg.now())) journal.warn("email expired kind={} partner={}", job.kind, job.partnerId.take(8))
        val groups = store.outbox.due(cfg.now())
            .groupBy { if (it.kind == "alert") "alert|${it.to}|${it.deviceId}|${it.partnerId}" else it.id }
        for (group in groups.values) {
            var jobs = group
            val first = jobs.first()
            var ids = jobs.map { it.id }.toSet()
            var importantOnly = false
            // Recheck who may get this mail at send time. Account notices keep their own delivery rules.
            if (first.kind != "notice") {
                val now = cfg.now()
                val partner = store.device(first.deviceId)?.partners?.firstOrNull { it.id == first.partnerId }
                if (partner == null || !partner.ready || partner.email != first.to || !partner.emailsAlerts(now)) {
                    store.outbox.drop(ids)
                    journal.info("queued email canceled kind={} partner={}", first.kind, first.partnerId.take(8))
                    continue
                }
                val prefs = partner.prefs()
                importantOnly = prefs.level == AlertPrefs.Level.IMPORTANT
                if (prefs.quiet && AlertPrefs.inQuiet(prefs, AlertPrefs.hour(prefs, now))) {
                    store.outbox.defer(ids, now + 60_000L)
                    continue
                }
                if (first.kind == "alert" && jobs.any { it.minor.isNotEmpty() }) {
                    jobs = transferDailyMail(first.deviceId, partner, jobs, now)
                    if (jobs.isEmpty()) continue
                    ids = jobs.map { it.id }.toSet()
                }
            }
            val lines = jobs.flatMap { job ->
                if (importantOnly) job.lines.filterIndexed { i, _ -> i !in job.minor } else job.lines
            }
            if (lines.isEmpty() && first.html.isEmpty() && first.kind in setOf("alert", "held")) {
                store.outbox.drop(ids)
                continue
            }
            if (!mayEmail(first.to)) {
                journal.info("email throttled partner={}", first.partnerId.take(8))
                store.outbox.defer(ids, cfg.now() + cfg.emailMinIntervalMs)
                continue
            }
            val subject = when {
                first.kind == "held" -> heldSubject(lines.size)
                jobs.size == 1 -> first.subject
                else -> "${lines.size} alerts"
            }
            val body = if (lines.isEmpty()) first.html else html(subject, lines, first.link)
            val accepted = runCatching { notifier.email(first.to, "Focus Fence: $subject", body) }.getOrDefault(false)
            if (accepted) store.outbox.markSent(ids, cfg.now()) else store.outbox.markFailed(ids, cfg.now())
        }
    }

    /** Keep a durable receipt beside the held lines until the outbox can no longer retry the source job. */
    private fun transferDailyMail(
        deviceId: String, partner: Store.Partner, jobs: List<Outbox.MailJob>, now: Long,
    ): List<Outbox.MailJob> {
        val candidates = jobs.filter { it.minor.isNotEmpty() }
        if (partner.prefs().level != AlertPrefs.Level.DAILY && candidates.none { it.id in partner.dailyTransfers }) return jobs
        val moved = store.updateDevice(deviceId) { device ->
            val current = device.partners.firstOrNull { it.id == partner.id } ?: return@updateDevice emptySet()
            val receipts = current.dailyTransfers.filterValues { now - it <= Outbox.EXPIRE_MS }
            if (current.prefs().level == AlertPrefs.Level.DAILY) {
                val new = candidates.filter { it.id !in receipts }
                val held = new.flatMap { job ->
                    job.lines.mapIndexedNotNull { i, line ->
                        if (i in job.minor) Store.AlertEntry(job.createdMs, line, important = false) else null
                    }
                }
                current.held = (current.held + held).takeLast(HELD_KEEP)
                current.dailyTransfers = receipts + new.associate { it.id to it.createdMs }
            } else {
                current.dailyTransfers = receipts
            }
            candidates.filter { it.id in current.dailyTransfers }.map { it.id }.toSet()
        }.orEmpty()
        if (moved.isEmpty()) return jobs
        store.outbox.removeMinor(moved)
        return jobs.mapNotNull { job ->
            if (job.id !in moved) job
            else {
                val lines = job.lines.filterIndexed { i, _ -> i !in job.minor }
                if (lines.isEmpty()) null else job.copy(lines = lines, minor = emptySet())
            }
        }
    }

    /** One partner, now, whatever their alert choices: being removed, or a device added in their name. */
    suspend fun emailOne(p: Store.Partner, subject: String, lines: List<String>) {
        if (p.email.isEmpty()) return
        // The address is kept in the job: this still goes after the partner's record is deleted.
        queue("", p, subject, lines.map { Store.AlertEntry(cfg.now(), it) }, "notice")
        drain()
    }

    private fun heldSubject(count: Int) = "$count alert${if (count == 1) "" else "s"} held for you"

    /** Stage each due digest in the same device write that clears its held lines. */
    private fun flushHeld(deviceId: String, now: Long) = synchronized(store.lock(deviceId)) {
        val device = store.device(deviceId) ?: return@synchronized
        moveStagedMail(device, now)
        var changed = false
        for (p in device.partners) {
            if (!p.ready || p.held.isEmpty()) continue
            val prefs = p.prefs()
            val day = AlertPrefs.day(prefs, now)
            if (!AlertPrefs.flushDue(prefs, AlertPrefs.hour(prefs, now), day, p.lastFlushDay, true)) continue
            if (p.emailsAlerts(now)) {
                val entries = p.held.map { it.copy(text = "${Web.time(it.t)}: ${it.text}") }
                device.stagedAlertMail = device.stagedAlertMail + mailJob(device.id, p, heldSubject(entries.size),
                    entries, "held", id = "alert:${device.id}:held:$day:${p.id}")
            }
            p.held = emptyList()
            p.lastFlushDay = day
            changed = true
        }
        if (changed) {
            store.saveDevice(device)
            moveStagedMail(device, now)
        }
    }

    /** Alert lines for a raw uploaded batch. */
    fun alertLines(recordsRaw: String): List<String> =
        recordsRaw.lineSequence().filter { it.isNotBlank() }
            .mapNotNull { LogJson.decode(it)?.let(Digest::alertText) }
            .toList()

    /** The phone checked in after partners were told it was silent: say so, so the silence isn't left hanging. */
    suspend fun checkedIn(deviceId: String, account: String? = null) {
        val silentSince = store.markSeen(deviceId, cfg.now()) ?: return
        val device = store.device(deviceId) ?: return
        val back = "The phone is checking in again after ${minutes(cfg.now() - silentSince)} without a check-in."
        toPartners(device, "phone is back", listOf(if (account != null) "$back $account" else back), minor = setOf(0))
    }

    /** One pass of the background checks: silent devices and weekly reports. */
    suspend fun sweep() {
        val now = cfg.now()
        for (d in store.allDevices()) {
            if (d.stagedAlertMail.isNotEmpty() || d.partners.any { it.held.isNotEmpty() }) flushHeld(d.id, now)
            if (d.partners.none { it.ready }) continue
            // The dead man's switch: the phone checks in about every 15 minutes (measured 2026-11-25), so silence past
            // cfg.staleMs means several missed check-ins, not one slow one.
            if (!d.staleAlerted && now - d.lastSeenMs > cfg.staleMs) {
                store.updateDevice(d.id) { it.staleAlerted = true }
                toPartners(
                    d, "phone went silent",
                    listOf("The phone hasn't checked in for ${minutes(now - d.lastSeenMs)}. Protection may be off, the phone may be off or out of signal, or the app may have been removed. If it reconnects, you'll be told what happened meanwhile."),
                )
            }
            if (now - d.lastReportMs >= cfg.reportEveryMs) {
                // D-023: the server can't read the report, so the email is only a pointer to it.
                for (p in d.partners.filter { it.ready && it.emailsAlerts(now) }) {
                    store.outbox.add(Outbox.MailJob(
                        to = p.email, subject = "weekly report", kind = "weekly", deviceId = d.id, partnerId = p.id, createdMs = now,
                        html = "<p>This week's Focus Fence report is ready. It is end-to-end encrypted, so it opens in your browser, " +
                            "not in this email.</p><p><a href=\"${link(p)}\">Open the report</a>.</p>",
                    ))
                }
                store.updateDevice(d.id) { it.lastReportMs = now }
            }
        }
        // Retries, and mail our own rate limit put off.
        drain()
    }

    companion object {
        /** Held alerts per partner: a week of a busy phone still fits; the report has the rest. */
        const val HELD_KEEP = 50

        /** "50 minutes", "3 h 5 min". */
        fun minutes(ms: Long): String {
            val m = ms / 60_000
            return if (m < 90) "$m minutes" else "${m / 60} h ${m % 60} min"
        }
    }
}
