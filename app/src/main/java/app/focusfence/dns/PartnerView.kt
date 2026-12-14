package app.focusfence.dns

/**
 * The simple app for someone who is only a partner (2026-12-13): one screen of the people they support, no tabs, no
 * setup. Pure so the rules are tested; MainActivity and PartnerHomeFragment supply the state.
 */
object PartnerView {
    private const val WEEK_MS = 7 * 86_400_000L

    /**
     * Whether to show the partner screen instead of the full app. On its own, never once this phone protects itself (it
     * has its own device on a server, or the filter is on) or its owner asked for the full app; then when it follows
     * someone's report or its owner said at first run they're here to support someone. [chosePartner] is the owner
     * turning it on in Settings (2026-12-13): that wins while they follow anyone, even on a protected phone, whose
     * filter and checks keep running.
     */
    fun show(ownDevice: Boolean, filterOn: Boolean, choseFull: Boolean, reports: Int, choseSupport: Boolean,
             chosePartner: Boolean = false): Boolean = when {
        chosePartner && reports > 0 -> true
        else -> !ownDevice && !filterOn && !choseFull && (reports > 0 || choseSupport)
    }

    enum class State { CLEAR, LOOK, OFF, WAITING, GONE }

    data class Person(val state: State, val alertsThisWeek: Int, val latest: String?, val offSince: Long?)

    /** One person's line on the partner screen, from the alerts this phone has received ("t\ttext", newest last). */
    fun person(alerts: List<Pair<Long, String>>, now: Long, keyReady: Boolean, linkGone: Boolean): Person {
        val week = alerts.filter { it.first in (now - WEEK_MS)..now }.sortedBy { it.first }
        val off = Digest.filterOffSince(alerts)
        val state = when {
            linkGone -> State.GONE
            !keyReady -> State.WAITING
            off != null -> State.OFF
            week.isNotEmpty() -> State.LOOK
            else -> State.CLEAR
        }
        return Person(state, week.size, week.lastOrNull()?.second, off)
    }

    fun parseAlerts(s: String): List<Pair<Long, String>> = s.lineSequence().mapNotNull { line ->
        val i = line.indexOf('\t')
        if (i <= 0) null else line.substring(0, i).toLongOrNull()?.let { it to line.substring(i + 1) }
    }.toList()
}
