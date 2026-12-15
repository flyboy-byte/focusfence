package app.focusfence.dns

/**
 * The pieces of protection and whether each is on, in the order a person would set them up (plan 25 item 5). First
 * run's last screen and the Guide both list exactly this, so the two never disagree. Inputs are passed in; the screens
 * read the phone.
 */
object SetupStatus {
    enum class Piece {
        FILTER, SCREEN_CHECKS, STRICT, UNINSTALL, PARTNER, ADS,

        /**
         * Android's "Block connections without VPN". Unlike the others, off is the good state: with it on, the DNS-only
         * tunnel cuts the phone's internet (VpnHealth.LOCKDOWN).
         */
        LOCKDOWN,
    }

    /** [problem]: something chosen or needed isn't working. An extra that is simply off is a choice, not a fault. */
    data class Row(val piece: Piece, val on: Boolean, val problem: Boolean = false)

    /**
     * [checksWanted]: screen checks were turned on, whether or not they can run ([screenChecks]). [lockdown] is
     * `DnsVpnService.alwaysOnState`: "lockdown", "on", "off" or "unknown".
     */
    fun rows(
        filterRunning: Boolean, screenChecks: Boolean, checksWanted: Boolean, strict: Boolean, uninstallProtection: Boolean,
        partner: Boolean, ads: Boolean, lockdown: String,
    ): List<Row> = listOf(
        Row(Piece.FILTER, filterRunning, problem = !filterRunning),
        Row(Piece.SCREEN_CHECKS, screenChecks, problem = checksWanted && !screenChecks),
        Row(Piece.STRICT, strict),
        Row(Piece.UNINSTALL, uninstallProtection),
        Row(Piece.PARTNER, partner),
        Row(Piece.ADS, ads),
        Row(Piece.LOCKDOWN, lockdown != "lockdown", problem = lockdown == "lockdown"),
    )

    /** The filter, and anything that needs fixing. */
    fun main(rows: List<Row>) = rows.filter { it.piece == Piece.FILTER || it.problem }

    /** The rest: optional, on or off. Android's lockdown setting is only worth a line when it's a problem. */
    fun extras(rows: List<Row>) = rows.filter { it.piece != Piece.FILTER && it.piece != Piece.LOCKDOWN && !it.problem }

    enum class Headline { PROTECTED, FIX, OFF }

    /** [filterProblem]: running, but lookups fail or go around it (`ui/Health`). */
    fun headline(rows: List<Row>, filterProblem: Boolean): Headline = when {
        rows.any { it.piece == Piece.FILTER && !it.on } -> Headline.OFF
        filterProblem || rows.any { it.problem } -> Headline.FIX
        else -> Headline.PROTECTED
    }
}
