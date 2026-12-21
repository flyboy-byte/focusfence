package app.focusfence.dns

import app.focusfence.dns.VpnHealth.State
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthHoldTest {
    private val min = 60_000L

    @Test
    fun aQuickWobbleIsNotShown() {
        val h = HealthHold()
        assertEquals(State.OK, h.accept(State.DEGRADED, 0))
        assertEquals(State.OK, h.accept(State.DEGRADED, 1 * min))
        assertEquals(State.OK, h.accept(State.OK, 90_000))
    }

    @Test
    fun aSteadyChangeShowsAfterTheHold() {
        val h = HealthHold()
        h.accept(State.UPSTREAM_DOWN, 0)
        assertEquals(State.OK, h.accept(State.UPSTREAM_DOWN, 119_000))
        assertEquals(State.UPSTREAM_DOWN, h.accept(State.UPSTREAM_DOWN, 2 * min))
    }

    @Test
    fun flippingBetweenTroubleStatesNeverSettles() {
        val h = HealthHold()
        var now = 0L
        repeat(20) {
            h.accept(State.DEGRADED, now); now += 30_000
            assertEquals(State.OK, h.accept(State.UPSTREAM_DOWN, now)); now += 30_000
        }
    }

    @Test
    fun oneBadStretchIsOneChange() {
        val h = HealthHold()
        h.accept(State.DEGRADED, 0)
        assertEquals(State.DEGRADED, h.accept(State.DEGRADED, 2 * min))
        assertEquals(State.DEGRADED, h.accept(State.UPSTREAM_DOWN, 3 * min))
        assertEquals(State.DEGRADED, h.accept(State.OFFLINE, 9 * min))
        h.accept(State.OK, 10 * min)
        assertEquals(State.OK, h.accept(State.OK, 12 * min + 1))
    }

    @Test
    fun realProblemsAreImmediateAndSoIsLeavingThem() {
        val h = HealthHold()
        assertEquals(State.LOCKDOWN, h.accept(State.LOCKDOWN, 0))
        assertEquals(State.OK, h.accept(State.OK, 1_000))
        assertEquals(State.SILENT, h.accept(State.SILENT, 2_000))
        assertEquals(State.DEGRADED, h.accept(State.DEGRADED, 3_000))
    }

    @Test
    fun resetStartsClean() {
        val h = HealthHold()
        h.accept(State.OFFLINE, 0); h.accept(State.OFFLINE, 3 * min)
        h.reset()
        assertEquals(State.OK, h.accept(State.OK, 4 * min))
    }
}
