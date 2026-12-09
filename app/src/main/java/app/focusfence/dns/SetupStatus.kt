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

    data class Row(val piece: Piece, val on: Boolean)

    /** [lockdown] is `DnsVpnService.alwaysOnState`: "lockdown", "on", "off" or "unknown". */
    fun rows(
        filterRunning: Boolean, screenChecks: Boolean, strict: Boolean, uninstallProtection: Boolean,
        partner: Boolean, ads: Boolean, lockdown: String,
    ): List<Row> = listOf(
        Row(Piece.FILTER, filterRunning),
        Row(Piece.SCREEN_CHECKS, screenChecks),
        Row(Piece.STRICT, strict),
        Row(Piece.UNINSTALL, uninstallProtection),
        Row(Piece.PARTNER, partner),
        Row(Piece.ADS, ads),
        Row(Piece.LOCKDOWN, lockdown != "lockdown"),
    )

    fun onCount(rows: List<Row>) = rows.count { it.on }

    /** Pieces to fix first: the ones that are off, in order. */
    fun off(rows: List<Row>) = rows.filter { !it.on }

    fun allOn(rows: List<Row>) = rows.all { it.on }
}
