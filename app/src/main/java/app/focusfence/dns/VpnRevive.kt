package app.focusfence.dns

/**
 * What to do about a filter that was left on and isn't running (plan 19). Android can kill the app and bring back its
 * process and accessibility service without the filter, and then nothing starts it until a reboot, an update or
 * someone opening the app. Pure: `vpn/VpnKeeper` reads the phone and acts. Times are wall-clock milliseconds, since
 * the state outlives the process.
 */
object VpnRevive {
    /** Between two attempts to start it, so a filter that can't start isn't tried at every check. */
    const val RETRY_MS = 5 * 60_000L
    /** Off this long: the owner and partners are told it is still off. The first "stopped" alert goes out at once. */
    const val TELL_AFTER_MS = 15 * 60_000L
    const val REPEAT_MS = 4 * 3_600_000L

    /** All 0 while the filter runs or isn't wanted. */
    data class State(val offSince: Long = 0, val lastTry: Long = 0, val lastTold: Long = 0)

    data class Plan(val start: Boolean, val tell: Boolean, val state: State)

    /**
     * [wanted]: the owner left the filter on. [restarting]: a restart is under way and will bring it back.
     * [blocked]: starting it would be wrong or can't work (disconnected on purpose, another VPN, consent gone).
     */
    fun plan(wanted: Boolean, running: Boolean, restarting: Boolean, blocked: Boolean, s: State, now: Long): Plan {
        if (!wanted || running) return Plan(start = false, tell = false, state = State())
        if (restarting) return Plan(start = false, tell = false, state = s)
        // A stored time later than now means the clock moved back: treat it as never.
        fun past(t: Long) = if (t in 1..now) t else 0L
        val off = past(s.offSince).takeIf { it > 0 } ?: now
        val tried = past(s.lastTry)
        val told = past(s.lastTold)
        val start = !blocked && (tried == 0L || now - tried >= RETRY_MS)
        val tell = now - off >= TELL_AFTER_MS && (told == 0L || now - told >= REPEAT_MS)
        return Plan(start, tell, State(off, if (start) now else tried, if (tell) now else told))
    }
}
