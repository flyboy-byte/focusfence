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
}
