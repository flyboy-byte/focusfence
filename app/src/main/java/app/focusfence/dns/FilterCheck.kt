package app.focusfence.dns

/**
 * "Check it works" (plan 29 B): the app looks up a made-up name the way any app would, and only the filter can answer it.
 * The name goes through the same decision as every lookup ([Blocklist.DOH_BYPASS_GUARDS] holds [HOST]), so a pass means
 * lookups reach the filter and come back blocked. `.invalid` exists nowhere (RFC 6761): past the filter there's no answer.
 */
object FilterCheck {
    const val HOST = "filter-check.invalid"

    enum class Result { WORKS, OFF, OTHER_VPN, LOCKDOWN, PRIVATE_DNS, NOT_REACHED }

    /** A new name each time, so no cached answer from a minute ago can pass for the filter. */
    fun name(random: Long): String = "t" + java.lang.Long.toHexString(random) + "." + HOST

    /** [stopped]: the lookup came back as 0.0.0.0 or ::, which only the filter says for this name. */
    fun result(running: Boolean, otherVpn: Boolean, lockdown: Boolean, privateDns: Boolean, stopped: Boolean): Result = when {
        !running -> if (otherVpn) Result.OTHER_VPN else Result.OFF
        lockdown -> Result.LOCKDOWN // filtering may work, but the phone has no internet: that is what needs saying
        stopped -> Result.WORKS
        privateDns -> Result.PRIVATE_DNS
        else -> Result.NOT_REACHED
    }
}
