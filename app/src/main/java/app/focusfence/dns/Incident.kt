package app.focusfence.dns

/**
 * What a finding is worth telling a partner (plan 21 follow-up, 2026-12-02): how sure it is, and whether it is the
 * scene they were already told about.
 */
class Incident(private val sameWithinMs: Long = WINDOW_MS, private val longestMs: Long = LONGEST_MS) {

    /** What one capture's finding comes to. */
    enum class Level { NOTHING, RECHECK, QUIET, SAME_SCENE, ALERT }

    /** [why] is [FlagPolicy.decide]'s answer. Call [told] once an ALERT has actually been queued. */
    fun level(pkg: String, why: String?, hash: Long?, now: Long): Level = when {
        why == null -> Level.NOTHING
        why == FlagPolicy.RECHECK -> Level.RECHECK
        uncertain(why) -> Level.QUIET
        continues(pkg, hash, now) -> Level.SAME_SCENE
        else -> Level.ALERT
    }

    private class Open(val hash: Long, val first: Long, var last: Long)

    private val open = HashMap<String, Open>()

    /**
     * Whether a finding in [pkg] showing [hash] is the scene already alerted there. It is while the picture stays close
     * and findings keep coming, for at most [longestMs]; after that, or on a new picture, it is news again. A picture
     * that couldn't be compared ([hash] null) is always news.
     */
    @Synchronized
    fun continues(pkg: String, hash: Long?, now: Long): Boolean {
        val o = open[pkg] ?: return false
        if (hash == null || now - o.last !in 0..sameWithinMs || now - o.first > longestMs) return false
        if (ImageHash.distance(o.hash, hash) > SAME_PICTURE) return false
        o.last = now
        return true
    }

    /** A partner was told about [hash] in [pkg]. */
    @Synchronized
    fun told(pkg: String, hash: Long?, now: Long) {
        if (hash == null) open.remove(pkg) else open[pkg] = Open(hash, now, now)
    }

    companion object {
        const val WINDOW_MS = 10 * 60_000L
        const val LONGEST_MS = 30 * 60_000L
        private const val SAME_PICTURE = 10

        /**
         * Findings that go to quiet review instead of an alert: a weak match that was only seen twice ("repeat"). The
         * same model repeating itself is not a second opinion. Sure nudity, explicit words just before, and the first
         * model's own rules when the body check can't run still alert.
         */
        fun uncertain(why: String?): Boolean = why == "repeat"
    }
}
