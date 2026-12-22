package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserSwitchTest {
    private val t = 1_000_000_000L
    private fun record(state: String, detail: String? = null) = LogEvents.service(t, UserSwitch.COMP, state, detail)

    @Test
    fun awayThenBackSaysForHowLong() {
        val away = UserSwitch.change(UserSwitch.NOT_AWAY, false, t)!!
        assertEquals(UserSwitch.Change(UserSwitch.AWAY, null, t), away)
        assertEquals(UserSwitch.Change(UserSwitch.BACK, "min=12", UserSwitch.NOT_AWAY), UserSwitch.change(away.awaySince, true, t + 12 * 60_000))
    }

    @Test
    fun theSameNewsTwiceIsToldOnce() {
        assertNull(UserSwitch.change(t, false, t + 5))
        assertNull(UserSwitch.change(UserSwitch.NOT_AWAY, true, t))
    }

    @Test
    fun notKnowingChangesNothing() {
        assertNull(UserSwitch.change(UserSwitch.NOT_AWAY, null, t))
        assertNull(UserSwitch.change(t, null, t + 5))
    }

    @Test
    fun aClockSetBackIsNotANegativeTime() = assertEquals("min=0", UserSwitch.change(t, true, t - 60_000)!!.detail)

    @Test
    fun leavingIsAnAlertAndComingBackIsAReportLine() {
        assertEquals(UserSwitch.AWAY_LINE, Digest.urgentText(record(UserSwitch.AWAY)))
        assertEquals(AlertKind.LOOK, AlertKind.of(UserSwitch.AWAY_LINE))
        val back = record(UserSwitch.BACK, "min=12")
        assertNull(Digest.urgentText(back))
        assertEquals("Back from another user on this phone after 12 min", Digest.alertText(back))
    }

    @Test
    fun timesReadPlainly() {
        assertEquals("Back from another user on this phone after less than a minute", UserSwitch.backLine("min=0"))
        assertEquals("Back from another user on this phone after 2 h", UserSwitch.backLine("min=120"))
        assertEquals("Back from another user on this phone after 1 h 5 min", UserSwitch.backLine("min=65"))
        assertEquals("Back from another user on this phone", UserSwitch.backLine(null))
    }
}
