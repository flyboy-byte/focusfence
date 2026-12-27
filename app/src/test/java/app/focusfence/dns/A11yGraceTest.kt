package app.focusfence.dns

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class A11yGraceTest {
    private fun hidden(bound: Boolean = false, screenOn: Boolean = true, away: Boolean = false, unbound: Long = 0, on: Long = 0, now: Long) =
        A11yGrace.hidesState(bound, screenOn, away, unbound, on, now)

    @Test fun aServiceTakenDownWithTheScreenIsNotNews() {
        assertTrue(hidden(screenOn = false, now = 3_600_000))
        assertTrue("just back on", hidden(unbound = 0, on = 3_600_000, now = 3_602_000))
    }

    @Test fun oneThatStaysDownWhileThePhoneIsUsedIs() = assertFalse(hidden(on = 10_000, now = 10_000 + A11yGrace.MS))

    @Test fun boundIsAlwaysReportedAndAnotherUserIsNot() {
        assertFalse(hidden(bound = true, screenOn = false, now = 0))
        assertTrue(hidden(away = true, now = 3_600_000))
    }
}
