package app.focusfence.dns

/**
 * A partner's phone buzzes at most once an hour for the kinds of alert that arrive in runs (flagged screenshots,
 * explicit words, repeated blocked tries about one person). The others in that hour join the same notification
 * quietly: a phone that buzzes for each teaches its owner to ignore it. Everything else, such as the filter turning
 * off or a request for an OK, always makes its sound. Nothing is dropped. Pure, so it is tested on the JVM.
 */
object AlertGroup {
    const val QUIET_MS = 60 * 60_000L
    /** Kept for the next notification; the report has the rest. */
    private const val KEEP = 50

    data class Line(val t: Long, val text: String)

    /** [lines] to show (the last hour's, oldest first), whether to [sound], and when a run last made a sound. */
    class Post(val lines: List<Line>, val sound: Boolean, val soundedAt: Long)

    /** [shown] and [soundedAt] are the previous [Post]'s; [new] are the alerts that have just arrived. */
    fun post(shown: List<Line>, new: List<String>, soundedAt: Long, now: Long): Post {
        val sound = new.any { !Digest.arrivesInRuns(it) } || now - soundedAt !in 0 until QUIET_MS
        val lines = (shown.filter { now - it.t in 0 until QUIET_MS } + new.map { Line(now, it) }).takeLast(KEEP)
        return Post(lines, sound, if (sound && new.any(Digest::arrivesInRuns)) now else soundedAt)
    }

    fun encode(lines: List<Line>): String =
        lines.joinToString("\n") { "${it.t}\t${it.text.replace('\n', ' ').replace('\t', ' ')}" }

    fun decode(s: String?): List<Line> = s.orEmpty().lineSequence().mapNotNull { row ->
        val t = row.substringBefore('\t').toLongOrNull() ?: return@mapNotNull null
        Line(t, row.substringAfter('\t', ""))
    }.toList()
}
