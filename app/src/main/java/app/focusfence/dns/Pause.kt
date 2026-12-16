package app.focusfence.dns

/**
 * Plan 30 (D-055): pausing blocking for 10 minutes. The filter keeps running and every lookup is judged as usual; what is
 * blocked is let through and written down instead, so partners hear only if something risky opened. Pure: the store and
 * the services supply the clocks.
 */
object Pause {
    const val DURATION_MS = 10 * 60_000L

    /** Pauses that start at once. After that strict mode's wait applies. */
    const val FREE = 2
    const val WINDOW_MS = 24 * 3_600_000L

    /**
     * Whether a pause that ends at [untilElapsed] (SystemClock.elapsedRealtime) is still going. A pause belongs to one boot:
     * after a restart the clock starts again, so it is over, and changing the date can't stretch it.
     */
    fun running(untilElapsed: Long, savedBoot: Long, nowElapsed: Long, nowBoot: Long): Boolean =
        untilElapsed > 0 && savedBoot == nowBoot && nowElapsed < untilElapsed

    fun remainingMs(untilElapsed: Long, nowElapsed: Long): Long = (untilElapsed - nowElapsed).coerceIn(0, DURATION_MS)

    /** Starts inside the last 24 hours (any 24 hours, not a calendar day: four could run around midnight otherwise). */
    fun recent(starts: List<Long>, now: Long): List<Long> = starts.filter { now - it in 0 until WINDOW_MS }

    fun freeLeft(starts: List<Long>, now: Long): Int = (FREE - recent(starts, now).size).coerceAtLeast(0)

    /** Whether this decision is let through now. Guards stay: without them a browser's lookups leave the log. */
    fun opens(d: Categories.Decision, paused: Boolean): Boolean = paused && d.blocks && d.reason != LogEvents.REASON_GUARD

    /** What the service answers: the reason and categories stay, so the log says what it would have been. */
    fun effective(d: Categories.Decision): Categories.Decision = d.copy(blocks = false)

    /** The partner alert for a risky site that opened ([how] "opened": the address bar showed it; "looked_up": only the lookup). */
    fun openedLine(category: String, how: String): String {
        val label = (Categories.bundle(category)?.label ?: category).lowercase()
        val article = if (label.firstOrNull()?.let { it in "aeiou" } == true) "an" else "a"
        return (if (how == "looked_up") "Looked up $article $label site" else "Opened $article $label site") + " while blocking was paused"
    }

    /** The report's line when a pause ends. Never an alert. */
    fun endedLine(minutes: Int, flagged: Int): String =
        "Paused blocking for $minutes min" + if (flagged == 0) ", nothing flagged" else ", $flagged flagged"
}
