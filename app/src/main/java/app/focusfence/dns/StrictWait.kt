package app.focusfence.dns

/**
 * The owner's choice of how long strict mode's wait is: 10 (default), 15 or 20 minutes (2026-12-21, plan 28 section 3).
 * Pure, so the rules are tested. A longer wait is stricter and applies at once; a shorter one is a loosening, so it
 * only takes over after the wait now in force has gone by. A request already running keeps the wait it began with,
 * because [StrictLock.state] is given the time it opens, fixed when the request was made.
 */
object StrictWait {
    val OPTIONS = listOf(10, 15, 20)
    const val DEFAULT = 10

    fun normalize(min: Int): Int = if (min in OPTIONS) min else DEFAULT

    fun ms(min: Int): Long = normalize(min) * 60_000L

    /** What is saved: the wait in force, and a shorter one waiting to start at [pendingAt] (0 for none). */
    data class Setting(val minutes: Int, val pendingMin: Int = 0, val pendingAt: Long = 0)

    /** The setting as it stands at [now]: a pending shorter wait that has come due takes over. */
    fun settled(s: Setting, now: Long): Setting =
        if (s.pendingAt > 0 && now >= s.pendingAt) Setting(normalize(s.pendingMin)) else Setting(normalize(s.minutes), s.pendingMin, s.pendingAt)

    sealed class Change {
        data object None : Change()
        /** Takes effect now. */
        data class Longer(val setting: Setting) : Change()
        /** Starts at [Setting.pendingAt], after the current wait. */
        data class Shorter(val setting: Setting) : Change()
    }

    /** Asking for [wanted] when the setting is [current]. Asking for the wait in force cancels a pending shorter one. */
    fun choose(current: Setting, wanted: Int, now: Long): Change {
        val s = settled(current, now)
        val want = normalize(wanted)
        return when {
            want == s.minutes -> if (s.pendingAt > 0) Change.Longer(Setting(want)) else Change.None
            want > s.minutes -> Change.Longer(Setting(want))
            else -> if (s.pendingMin == want) Change.None else Change.Shorter(Setting(s.minutes, want, now + ms(s.minutes)))
        }
    }

    fun longerLine(min: Int) = "Strict mode: wait lengthened to $min min"
    fun shorterLine(fromMin: Int, toMin: Int) = "Strict mode: the wait will shorten to $toMin min after the current $fromMin min"
}
