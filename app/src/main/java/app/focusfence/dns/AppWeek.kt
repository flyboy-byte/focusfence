package app.focusfence.dns

/**
 * App time made easier to read, and apps installed in the last week. Pure: the phone supplies installs from
 * PackageManager and per-day app time from [AppTime]; the sealed report and the Blocking tab show the result.
 */
object AppWeek {
    const val NEW_DAYS = 7
    private const val DAY_MS = 86_400_000L
    /** A change smaller than this against the usual day isn't worth an arrow. */
    const val NOTABLE_MS = 10 * 60_000L

    data class Install(val pkg: String, val label: String, val firstInstallMs: Long)

    /** Apps first installed within [days] of [now], newest first, without [skip] (this app, the launcher). */
    fun newInstalls(all: List<Install>, now: Long, skip: Set<String> = emptySet(), days: Int = NEW_DAYS, max: Int = 20): List<Install> =
        all.filter { it.pkg !in skip && it.firstInstallMs in (now - days * DAY_MS)..now }
            .distinctBy { it.pkg }.sortedByDescending { it.firstInstallMs }.take(max)

    /**
     * The usual day for each app: the mean over [before], the earlier days that had any phone time at all (a day the
     * phone was off or the data is gone says nothing). An app missing on such a day counts 0 for it. Null with no days.
     */
    fun usual(before: List<Map<String, Long>>): Map<String, Long>? {
        val days = before.filter { d -> d.values.any { it > 0 } }
        if (days.isEmpty()) return null
        val sum = HashMap<String, Long>()
        days.forEach { d -> d.forEach { (p, ms) -> sum[p] = (sum[p] ?: 0L) + ms } }
        return sum.mapValues { it.value / days.size }
    }

    /** Today against the usual day, signed milliseconds, or null when there's no usual day or the change is small. */
    fun change(todayMs: Long, usual: Map<String, Long>?, pkg: String): Long? {
        if (usual == null) return null
        val d = todayMs - (usual[pkg] ?: 0L)
        return d.takeIf { kotlin.math.abs(it) >= NOTABLE_MS }
    }

    /** "pkg\tlabel" per line for the sealed report, so partners read "Instagram" instead of a package name. */
    fun names(labels: Map<String, String>): String =
        labels.entries.filter { it.value.isNotBlank() && it.value != it.key }
            .joinToString("\n") { "${clean(it.key)}\t${clean(it.value).take(40)}" }

    /** "pkg\tfirstInstallMs" per line, newest first ([Digest.pairs] format). */
    fun installLines(installs: List<Install>): String = Digest.pairs(installs.map { it.pkg to it.firstInstallMs })

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').trim()
}
