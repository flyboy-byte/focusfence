package app.focusfence.dns

/**
 * Home's Filter and Screen checks rows (plan 21, 4d): which one thing to say, in the order a person would fix them.
 */
object HomeStatus {
    enum class Filter { RUNNING, RESTARTING, OTHER_VPN, NEEDS_PERMISSION, STOPPED, OFF }

    /**
     * [consentMissing] is asked last and only when nothing else rules a start out: for an approved app, asking Android
     * takes the VPN slot from another one.
     */
    fun filter(running: Boolean, restarting: Boolean, otherVpn: Boolean, wanted: Boolean, revoked: Boolean, consentMissing: () -> Boolean): Filter = when {
        running -> Filter.RUNNING
        restarting -> Filter.RESTARTING
        otherVpn -> Filter.OTHER_VPN
        !wanted -> Filter.OFF
        !revoked && consentMissing() -> Filter.NEEDS_PERMISSION
        else -> Filter.STOPPED
    }

    enum class Checks { OFF, UNSUPPORTED, NO_ACCESSIBILITY, SERVICE_STOPPED, NO_APPS, FAILING, NO_PICTURE_ALERTS, ON }

    fun checks(
        shots: Boolean, text: Boolean, shotsSupported: Boolean, accessibilityOn: Boolean, serviceRunning: Boolean,
        anyAppWatched: Boolean, shotsFailing: Boolean, verifierFailed: Boolean = false,
    ): Checks = when {
        !shots && !text -> Checks.OFF
        !accessibilityOn -> Checks.NO_ACCESSIBILITY
        !serviceRunning -> Checks.SERVICE_STOPPED
        shots && !shotsSupported -> Checks.UNSUPPORTED
        !anyAppWatched -> Checks.NO_APPS
        shots && shotsFailing -> Checks.FAILING
        shots && verifierFailed -> Checks.NO_PICTURE_ALERTS
        else -> Checks.ON
    }

    /** What the whole app is doing, for Home's big card and the widget. */
    enum class Overall { PROTECTED, PAUSED, CHECKS_BROKEN, FILTER_PROBLEM, OFF }

    /**
     * A filter that is off or failing outranks everything. Checks the owner turned off, or a phone too old for them,
     * are a choice or a fact, not a fault; any other state than [Checks.ON] means something they asked for isn't
     * happening, so the card mustn't say all is well.
     */
    fun overall(running: Boolean, filterProblem: Boolean, checks: Checks, paused: Boolean = false): Overall = when {
        !running -> Overall.OFF
        filterProblem -> Overall.FILTER_PROBLEM
        // Plan 30: nothing is wrong, but it must never read as "Protected" while blocking is off.
        paused -> Overall.PAUSED
        checks == Checks.ON || checks == Checks.OFF || checks == Checks.UNSUPPORTED -> Overall.PROTECTED
        else -> Overall.CHECKS_BROKEN
    }
}
