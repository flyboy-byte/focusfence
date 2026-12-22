package app.focusfence.dns

/**
 * The phone being switched to another Android user (a second user or Guest), where this app's filter and checks don't
 * reach (plan 33). Android tells an app when its own user goes to the background and comes back, but not who took over.
 *
 * Pure: `monitor/UserSwitchWatch` supplies the broadcasts, the clock and the stored start. The same news can arrive twice
 * (a broadcast, then the check at a process start), so only a real change of state gives a [Change].
 */
object UserSwitch {
    const val COMP = "user"
    const val AWAY = "switched_away"
    const val BACK = "switched_back"

    /** What to log, and the start of the time away to remember ([NOT_AWAY] once back). */
    data class Change(val state: String, val detail: String?, val awaySince: Long)

    const val NOT_AWAY = 0L

    /** [foreground] is null when Android can't say (before Android 12, outside a broadcast): that changes nothing. */
    fun change(awaySince: Long, foreground: Boolean?, now: Long): Change? = when {
        foreground == false && awaySince == NOT_AWAY -> Change(AWAY, null, now)
        foreground == true && awaySince != NOT_AWAY ->
            // The wall clock can be set back while away; a negative time would be nonsense.
            Change(BACK, "min=${(now - awaySince).coerceAtLeast(0L) / 60_000}", NOT_AWAY)
        else -> null
    }

    const val AWAY_LINE = "Switched to another user on this phone, which Focus Fence doesn't cover"

    fun backLine(detail: String?): String {
        val min = detail.orEmpty().substringAfter("min=", "").substringBefore(',').toLongOrNull()
        return "Back from another user on this phone" + when {
            min == null -> ""
            min < 1 -> " after less than a minute"
            min < 60 -> " after $min min"
            min % 60 == 0L -> " after ${min / 60} h"
            else -> " after ${min / 60} h ${min % 60} min"
        }
    }
}
