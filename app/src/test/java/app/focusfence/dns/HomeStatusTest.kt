package app.focusfence.dns

import app.focusfence.dns.HomeStatus.Checks
import app.focusfence.dns.HomeStatus.Filter
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeStatusTest {
    private val never: () -> Boolean = { error("consent must not be asked here") }

    @Test
    fun consentIsOnlyAskedWhenNothingElseRulesAStartOut() {
        assertEquals(Filter.RUNNING, HomeStatus.filter(true, false, false, true, false, never))
        assertEquals(Filter.RESTARTING, HomeStatus.filter(false, true, false, true, false, never))
        assertEquals(Filter.OTHER_VPN, HomeStatus.filter(false, false, true, true, false, never))
        assertEquals(Filter.OFF, HomeStatus.filter(false, false, false, false, false, never))
        assertEquals(Filter.STOPPED, HomeStatus.filter(false, false, false, true, true, never))
        assertEquals(Filter.NEEDS_PERMISSION, HomeStatus.filter(false, false, false, true, false) { true })
        assertEquals(Filter.STOPPED, HomeStatus.filter(false, false, false, true, false) { false })
    }

    @Test
    fun checksSayTheFirstThingToFix() {
        fun c(shots: Boolean = true, a11y: Boolean = true, bound: Boolean = true, apps: Boolean = true, failing: Boolean = false, supported: Boolean = true) =
            HomeStatus.checks(shots, false, supported, a11y, bound, apps, failing)
        assertEquals(Checks.ON, c())
        assertEquals(Checks.OFF, c(shots = false))
        assertEquals(Checks.NO_ACCESSIBILITY, c(a11y = false, bound = false))
        assertEquals(Checks.SERVICE_STOPPED, c(bound = false))
        assertEquals(Checks.UNSUPPORTED, c(supported = false))
        assertEquals(Checks.NO_APPS, c(apps = false))
        assertEquals(Checks.FAILING, c(failing = true))
        assertEquals(Checks.NO_PICTURE_ALERTS, HomeStatus.checks(true, false, true, true, true, true, false, true))
        assertEquals(Checks.ON, HomeStatus.checks(false, true, true, true, true, true, false, true)) // text only
    }

    @Test fun brokenChecksAreNeverCalledProtected() {
        fun overall(c: HomeStatus.Checks) = HomeStatus.overall(running = true, filterProblem = false, checks = c)
        assertEquals(HomeStatus.Overall.PROTECTED, overall(HomeStatus.Checks.ON))
        assertEquals("turned off is a choice", HomeStatus.Overall.PROTECTED, overall(HomeStatus.Checks.OFF))
        assertEquals("an old phone is a fact", HomeStatus.Overall.PROTECTED, overall(HomeStatus.Checks.UNSUPPORTED))
        listOf(
            HomeStatus.Checks.NO_ACCESSIBILITY, HomeStatus.Checks.SERVICE_STOPPED, HomeStatus.Checks.NO_APPS,
            HomeStatus.Checks.FAILING, HomeStatus.Checks.NO_PICTURE_ALERTS,
        ).forEach { assertEquals(it.name, HomeStatus.Overall.CHECKS_BROKEN, overall(it)) }
        assertEquals(HomeStatus.Overall.OFF, HomeStatus.overall(false, false, HomeStatus.Checks.FAILING))
        assertEquals(HomeStatus.Overall.FILTER_PROBLEM, HomeStatus.overall(true, true, HomeStatus.Checks.FAILING))
    }
}
