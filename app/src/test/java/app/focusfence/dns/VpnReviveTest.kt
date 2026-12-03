package app.focusfence.dns

import app.focusfence.dns.VpnRevive.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnReviveTest {

    private val now = 1_000_000_000_000L
    private val minute = 60_000L

    private fun off(s: State = State(), at: Long = now, blocked: Boolean = false) =
        VpnRevive.plan(wanted = true, running = false, restarting = false, blocked = blocked, s = s, now = at)

    @Test
    fun nothingToDoWhileRunningOrTurnedOff() {
        val old = State(now - minute, now - minute, now - minute)
        for ((wanted, running) in listOf(false to false, false to true, true to true)) {
            val p = VpnRevive.plan(wanted, running, restarting = false, blocked = false, s = old, now = now)
            assertFalse(p.start)
            assertFalse(p.tell)
            assertEquals(State(), p.state)
        }
    }

    @Test
    fun aRestartUnderWayIsLeftAlone() {
        val old = State(offSince = now - 20 * minute)
        val p = VpnRevive.plan(wanted = true, running = false, restarting = true, blocked = false, s = old, now = now)
        assertFalse(p.start)
        assertFalse(p.tell)
        assertEquals(old, p.state)
    }

    @Test
    fun aMissingFilterIsStartedAtOnceAndRemembered() {
        val p = off()
        assertTrue(p.start)
        assertFalse(p.tell)
        assertEquals(State(offSince = now, lastTry = now), p.state)
    }

    @Test
    fun attemptsAreSpacedOut() {
        val first = off().state
        assertFalse(off(first, now + VpnRevive.RETRY_MS - 1).start)
        val again = off(first, now + VpnRevive.RETRY_MS)
        assertTrue(again.start)
        assertEquals(now, again.state.offSince)
    }

    @Test
    fun aBlockedFilterIsNeverStartedButIsStillReported() {
        val first = off(blocked = true)
        assertFalse(first.start)
        assertFalse(first.tell)
        val later = off(first.state, now + VpnRevive.TELL_AFTER_MS, blocked = true)
        assertFalse(later.start)
        assertTrue(later.tell)
    }

    @Test
    fun stillOffIsToldAfterAQuarterHourThenEveryFourHours() {
        var s = off().state
        assertFalse(off(s, now + VpnRevive.TELL_AFTER_MS - 1).tell)
        val first = off(s, now + VpnRevive.TELL_AFTER_MS)
        assertTrue(first.tell)
        s = first.state
        assertFalse(off(s, s.lastTold + VpnRevive.REPEAT_MS - 1).tell)
        assertTrue(off(s, s.lastTold + VpnRevive.REPEAT_MS).tell)
    }

    @Test
    fun aClockMovedBackStartsOverInsteadOfWaitingForever() {
        val future = State(now + 10 * minute, now + 10 * minute, now + 10 * minute)
        val p = off(future)
        assertTrue(p.start)
        assertFalse(p.tell)
        assertEquals(State(offSince = now, lastTry = now), p.state)
    }

    @Test
    fun anAutomaticStartNeverTakesOverAnotherVpnAndOpeningKeepsADisconnect() {
        for (why in VpnRevive.AutoWhy.values()) {
            org.junit.Assert.assertFalse(VpnRevive.autoStart(why, wanted = true, running = false, revoked = false, otherVpn = true))
            org.junit.Assert.assertFalse(VpnRevive.autoStart(why, wanted = false, running = false, revoked = false, otherVpn = false))
        }
        org.junit.Assert.assertFalse(VpnRevive.autoStart(VpnRevive.AutoWhy.OPENED, true, false, revoked = true, otherVpn = false))
        org.junit.Assert.assertTrue(VpnRevive.autoStart(VpnRevive.AutoWhy.BOOT, true, false, revoked = true, otherVpn = false))
        org.junit.Assert.assertTrue(VpnRevive.autoStart(VpnRevive.AutoWhy.UPDATE, true, false, revoked = true, otherVpn = false))
    }
}
