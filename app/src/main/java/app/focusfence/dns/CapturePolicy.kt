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

    /** targetMs = mean gap between captures; minMs = hard floor (also the API's own rate limit guard). */
    enum class Level(val targetMs: Long, val minMs: Long) {
        LOW(4 * 60_000, 2 * 60_000),
        // 2026-12-13: Standard and High twice as often as before (90 s and 45 s), and Very high added.
        STANDARD(60_000, 30_000),
        HIGH(30_000, 15_000),
        VERY_HIGH(15_000, 8_000),
    }

    /**
     * With the website filter off nothing is blocked, so the screen check is all that's left: gaps are this many times
     * shorter (owner's setting, on by default), never under [FILTER_OFF_FLOOR_MS].
     */
    const val FILTER_OFF_DIVISOR = 3
    const val FILTER_OFF_FLOOR_MS = 5_000L

    /**
     * The next time a capture is due after one at [lastAt]. [rnd] in [0,1) is a
     * random draw. The gap is uniform in [minMs, 2*targetMs - minMs], so its
     * mean is exactly targetMs and it never dips below the floor.
     */
    fun nextDueAt(lastAt: Long, level: Level, rnd: Double, sameStreak: Int = 0, group: WatchScope.Group = WatchScope.Group.OTHER,
                  filterOff: Boolean = false): Long {
        val span = 2 * (level.targetMs - level.minMs)
        val interval = level.minMs + (rnd.coerceIn(0.0, 1.0) * span).toLong()
        val gap = interval * backoff(sameStreak) + groupOffsetMs(group)
        return lastAt + if (filterOff) maxOf(FILTER_OFF_FLOOR_MS, gap / FILTER_OFF_DIVISOR) else gap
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
