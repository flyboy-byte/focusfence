package app.focusfence.dns

/**
 * Steadies [VpnHealth]'s answer for the network-quality states (ok, offline, degraded, upstream down).
 * On weak signal the raw answer flipped between them a hundred times in a day (2026-12-19 export), each flip an
 * urgent log record and a notification. A change among those states now shows only after it has been the
 * answer for [holdMs], and a move from one trouble state to another inside one bad stretch isn't shown at all. Real filter problems (silent, bypassed, lockdown) go through at once, and leaving one
 * is not held either. Pure, so the timing is tested.
 */
class HealthHold(private val holdMs: Long = 2 * 60_000L) {
    private var shown = VpnHealth.State.OK
    private var candidate: VpnHealth.State? = null
    private var candidateSince = 0L

    fun reset() {
        shown = VpnHealth.State.OK
        candidate = null
    }

    /** What to show now, given [raw] from [VpnHealth.evaluate] at [now]. */
    fun accept(raw: VpnHealth.State, now: Long): VpnHealth.State {
        if (raw == shown) {
            candidate = null
            return shown
        }
        if (raw !in QUALITY || shown !in QUALITY) {
            shown = raw
            candidate = null
            return shown
        }
        // One bad stretch is one change: moving between the trouble states inside it isn't news.
        if (raw in TROUBLE && shown in TROUBLE) {
            candidate = null
            return shown
        }
        if (candidate != raw) {
            candidate = raw
            candidateSince = now
        }
        if (now - candidateSince >= holdMs) {
            shown = raw
            candidate = null
        }
        return shown
    }

    companion object {
        private val TROUBLE = setOf(VpnHealth.State.OFFLINE, VpnHealth.State.DEGRADED, VpnHealth.State.UPSTREAM_DOWN)
        private val QUALITY = setOf(
            VpnHealth.State.OK, VpnHealth.State.OFFLINE, VpnHealth.State.DEGRADED, VpnHealth.State.UPSTREAM_DOWN,
        )
    }
}
