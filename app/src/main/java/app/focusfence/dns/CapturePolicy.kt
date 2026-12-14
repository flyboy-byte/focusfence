package app.focusfence.dns

/**
 * When to take an accountability screenshot. Pure so the timing logic is
 * unit-tested; the Android side supplies "is a watched app in front", "is the
 * screen on", the clock, and a random draw.
 *
 * Sampling is sparse and randomized on purpose: a fixed interval is both
 * predictable (easy to wait out) and wasteful. The interval is drawn uniformly
 * around the level's target so the mean matches the target but no two gaps are
 * the same. Capture never happens with the screen off or outside a watched app,
 * which is what keeps the battery cost bounded (measured via diag like
 * everything else).
 */
object CapturePolicy {

    data class Window(val generation: Long, val id: Int)

    /** A capture can only be attributed to an active window in the requested app. */
    fun window(requested: String, active: String?, id: Int?, generation: Long): Window? =
        if (active == requested && id != null && id >= 0) Window(generation, id) else null

    /**
     * Gap between captures, drawn uniformly in [minMs, maxMs] (owner's ranges, 2026-12-13). [VPN_PROTECT] uses its
     * own faster range ([offMinMs]..[offMaxMs]) while the website filter is off, since nothing is blocked then.
     * minMs is also the floor that keeps clear of the screenshot API's own rate limit.
     */
    enum class Level(val minMs: Long, val maxMs: Long, val offMinMs: Long = 0, val offMaxMs: Long = 0) {
        LOW(2 * 60_000, 6 * 60_000),
        STANDARD(45_000, 50_000),
        HIGH(30_000, 35_000),
        VPN_PROTECT(30_000, 35_000, 15_000, 20_000);

        val fasterWhenOff: Boolean get() = offMaxMs > 0
        fun min(filterOff: Boolean) = if (filterOff && fasterWhenOff) offMinMs else minMs
        fun max(filterOff: Boolean) = if (filterOff && fasterWhenOff) offMaxMs else maxMs

        companion object {
            /** A stored name; VERY_HIGH (4.3.0 only) became VPN_PROTECT. Unknown means Standard. */
            fun fromName(n: String?): Level = when (n) {
                "VERY_HIGH" -> VPN_PROTECT
                else -> values().firstOrNull { it.name == n } ?: STANDARD
            }
        }
    }

    /** Never closer than this, whatever the app group adds or takes away. */
    const val FLOOR_MS = 5_000L

    /**
     * The next time a capture is due after one at [lastAt]. [rnd] in [0,1) is a random draw; the gap is uniform in the
     * level's range for the filter's state, times the same-screen back-off, plus the app group's offset.
     */
    fun nextDueAt(lastAt: Long, level: Level, rnd: Double, sameStreak: Int = 0, group: WatchScope.Group = WatchScope.Group.OTHER,
                  filterOff: Boolean = false): Long {
        val lo = level.min(filterOff)
        val interval = lo + (rnd.coerceIn(0.0, 1.0) * (level.max(filterOff) - lo)).toLong()
        return lastAt + maxOf(FLOOR_MS, interval * backoff(sameStreak) + groupOffsetMs(group))
    }

    /**
     * A little more often where pictures are likeliest, a little less in games. Added after the back-off, so two apps
     * never differ from the usual gap by more than [GROUP_STEP_MS].
     */
    fun groupOffsetMs(group: WatchScope.Group): Long = when (group) {
        WatchScope.Group.BROWSERS, WatchScope.Group.VIDEO, WatchScope.Group.IMAGES, WatchScope.Group.SOCIAL -> -GROUP_STEP_MS
        WatchScope.Group.GAMES -> GROUP_STEP_MS
        WatchScope.Group.OTHER -> 0L
    }
    const val GROUP_STEP_MS = 5_000L

    /**
     * Battery (2026-11-25): each capture copies a full-screen bitmap, and about a quarter of them showed the same
     * screen as the one before. After [sameStreak] unchanged captures in a row the gap doubles, up to 4x; a changed
     * screen, a new window or another app resets it. Video and scrolling change the picture, so they never back off.
     */
    fun backoff(sameStreak: Int): Int = 1 shl sameStreak.coerceIn(0, 2)

    /** Next timer deadline when scope was refused or a capture was already running. */
    fun retryTimerAt(now: Long): Long = now + 15_000L

    fun shouldCapture(watchedForeground: Boolean, screenOn: Boolean, now: Long, nextDueAt: Long): Boolean =
        watchedForeground && screenOn && now >= nextDueAt
}
