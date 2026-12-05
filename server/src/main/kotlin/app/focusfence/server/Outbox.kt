package app.focusfence.server

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Partner mail waiting to be accepted by the provider (plan 21, R1). A job is on disk before whatever it came from is
 * cleared, and leaves "pending" only when the provider took it or it grew too old, so a refusal, an outage or a restart
 * never loses mail silently. Mail is at least once: a crash right after the provider accepts can send it twice.
 */
class Outbox(private val file: File) {

    @Serializable
    data class MailJob(
        val id: String = java.util.UUID.randomUUID().toString(),
        var to: String,
        var subject: String,
        /** Alert lines, built into one message when sent; empty for mail with its own [html]. */
        var lines: List<String> = emptyList(),
        var html: String = "",
        /** "alert" (combined with others to the same partner), "held", "weekly" or "notice". */
        val kind: String,
        var link: String = "",
        val deviceId: String = "",
        val partnerId: String = "",
        val createdMs: Long,
        var attempts: Int = 0,
        var nextTryMs: Long = createdMs,
        var state: String = PENDING,
        var doneMs: Long = 0,
        /** Indices of housekeeping lines. Jobs already on disk did not record importance. */
        var minor: Set<Int> = emptySet(),
    )

    data class Stats(val pending: Int, val oldestPendingMs: Long, val sent: Int, val expired: Int)

    /** One sender at a time: two drains would send the same job twice. */
    val sending = Mutex()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(MailJob.serializer())
    private var jobs: MutableList<MailJob> =
        if (!file.exists()) ArrayList()
        else runCatching { json.decodeFromString(serializer, file.readText()).toMutableList() }.getOrElse {
            // Keep the unreadable file for the operator rather than writing over it.
            file.renameTo(File(file.parentFile, file.name + ".bad"))
            ArrayList()
        }

    private fun save() {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, jobs))
        java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    @Synchronized
    fun add(job: MailJob) {
        addAndSave(job)
    }

    /** A device write may still reference this job after it was delivered or canceled. */
    @Synchronized
    fun addOnce(job: MailJob) {
        if (jobs.none { it.id == job.id }) addAndSave(job)
    }

    private fun addAndSave(job: MailJob) {
        val before = jobs
        jobs = before.map { it.copy() }.toMutableList()
        try {
            jobs.add(job)
            // Full: the oldest alert gives way, never a removal or new-device notice.
            while (jobs.count { it.state == PENDING } > MAX_PENDING) {
                val victim = jobs.firstOrNull { it.state == PENDING && it.kind != "notice" } ?: break
                finish(victim, EXPIRED, job.createdMs)
            }
            save()
        } catch (e: Exception) {
            jobs = before
            throw e
        }
    }

    /** Expires what is too old (returned, for the journal) and forgets finished jobs after a week. */
    @Synchronized
    fun tidy(now: Long): List<MailJob> {
        val expired = jobs.filter { it.state == PENDING && now - it.createdMs > EXPIRE_MS }
        // Copies for the journal, taken before the content goes.
        val gone = expired.map { it.copy() }
        expired.forEach { finish(it, EXPIRED, now) }
        val dropped = jobs.removeAll { it.state != PENDING && now - it.doneMs > KEEP_DONE_MS }
        if (expired.isNotEmpty() || dropped) save()
        return gone
    }

    /** A finished job keeps only what the counts need: no address, text or report link stays on disk. */
    private fun finish(job: MailJob, state: String, now: Long) {
        job.state = state; job.doneMs = now
        job.to = ""; job.subject = ""; job.lines = emptyList(); job.minor = emptySet(); job.html = ""; job.link = ""
    }

    /** Forgets jobs that must not be sent any more. */
    @Synchronized
    fun drop(ids: Set<String>) {
        var changed = false
        val removed = jobs.removeAll { it.id in ids && !it.id.startsWith("alert:") }
        for (job in jobs.filter { it.id in ids && it.state == PENDING }) {
            finish(job, CANCELED, job.createdMs)
            changed = true
        }
        if (changed || removed) save()
    }

    /** Takes the housekeeping lines out of waiting jobs, once they are held for the daily message. */
    @Synchronized
    fun removeMinor(ids: Set<String>) {
        val before = jobs
        jobs = jobs.mapNotNull { job ->
            if (job.state != PENDING || job.id !in ids) job
            else {
                val lines = job.lines.filterIndexed { i, _ -> i !in job.minor }
                when {
                    lines.isNotEmpty() -> job.copy(lines = lines, minor = emptySet())
                    job.id.startsWith("alert:") -> job.copy().also { finish(it, CANCELED, job.createdMs) }
                    else -> null
                }
            }
        }.toMutableList()
        try {
            save()
        } catch (e: Exception) {
            jobs = before
            throw e
        }
    }

    @Synchronized
    fun due(now: Long): List<MailJob> = jobs.filter { it.state == PENDING && it.nextTryMs <= now }.map { it.copy() }

    @Synchronized
    fun markSent(ids: Set<String>, now: Long) = change(ids) { finish(it, SENT, now) }

    @Synchronized
    fun markFailed(ids: Set<String>, now: Long) = change(ids) {
        it.nextTryMs = now + BACKOFF_MS[it.attempts.coerceAtMost(BACKOFF_MS.lastIndex)]
        it.attempts++
    }

    /** Not an attempt: our own rate limit said wait. */
    @Synchronized
    fun defer(ids: Set<String>, until: Long) = change(ids) { it.nextTryMs = until }

    private fun change(ids: Set<String>, block: (MailJob) -> Unit) {
        jobs.filter { it.id in ids }.forEach(block)
        save()
    }

    @Synchronized
    fun stats(now: Long): Stats {
        val pending = jobs.filter { it.state == PENDING }
        return Stats(
            pending.size, pending.minOfOrNull { it.createdMs }?.let { now - it } ?: 0,
            jobs.count { it.state == SENT && now - it.doneMs <= KEEP_DONE_MS },
            jobs.count { it.state == EXPIRED && now - it.doneMs <= KEEP_DONE_MS },
        )
    }

    companion object {
        const val CANCELED = "canceled"
        const val PENDING = "pending"
        const val SENT = "sent"
        const val EXPIRED = "expired"
        const val MAX_PENDING = 500
        const val EXPIRE_MS = 48L * 3_600_000
        const val KEEP_DONE_MS = 7L * 24 * 3_600_000
        private val BACKOFF_MS = longArrayOf(60_000, 5 * 60_000, 30 * 60_000, 2 * 3_600_000)
    }
}
