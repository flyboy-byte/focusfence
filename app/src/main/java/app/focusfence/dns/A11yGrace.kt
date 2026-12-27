package app.focusfence.dns

/**
 * Android takes the accessibility service down when the screen goes off and binds it again when it comes on (seen on
 * Android 17), and partners were told each time. Only an unbound service that stays unbound while this user is using
 * the phone is news. Turning the service off in settings is its own record (`a11y_enabled`) and isn't held.
 *
 * Times are elapsed-realtime milliseconds. Pure.
 */
object A11yGrace {
    const val MS = 60_000L

    /**
     * Whether `a11y_bound` should be left out of this integrity check. [away]: the phone is on another user, where
     * Android unbinds our service by design and the switch itself is what partners are told.
     */
    fun hidesState(bound: Boolean, screenOn: Boolean, away: Boolean, unboundSince: Long, screenOnSince: Long, now: Long): Boolean =
        !bound && (away || !screenOn || now - maxOf(unboundSince, screenOnSince) < MS)
}
