package app.focusfence.dns

/**
 * When a waiting lookup is no longer worth sending upstream: the app that asked has given up or retried by then, so
 * relaying it only holds up the ones behind it when the upstream is slow (plan 21, R14).
 */
object RelayAge {
    const val STALE_MS = 5_000L

    fun stale(submittedMs: Long, nowMs: Long): Boolean = nowMs - submittedMs > STALE_MS
}
