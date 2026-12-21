package app.focusfence.dns

import app.focusfence.dns.StrictWait.Change
import app.focusfence.dns.StrictWait.Setting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrictWaitTest {
    private val min = 60_000L

    @Test
    fun onlyTenFifteenTwentyAreAccepted() {
        assertEquals(10, StrictWait.normalize(0))
        assertEquals(10, StrictWait.normalize(60))
        assertEquals(15, StrictWait.normalize(15))
        assertEquals(20 * min, StrictWait.ms(20))
        assertEquals(10 * min, StrictWait.ms(7))
    }

    @Test
    fun longerAppliesAtOnce() {
        val c = StrictWait.choose(Setting(10), 20, 5_000)
        assertEquals(Change.Longer(Setting(20)), c)
    }

    @Test
    fun shorterWaitsOutTheCurrentWait() {
        val c = StrictWait.choose(Setting(20), 10, 1_000) as Change.Shorter
        assertEquals(Setting(20, 10, 1_000 + 20 * min), c.setting)
        assertEquals(20, StrictWait.settled(c.setting, 1_000 + 20 * min - 1).minutes)
        assertEquals(Setting(10), StrictWait.settled(c.setting, 1_000 + 20 * min))
    }

    @Test
    fun askingAgainOrForTheSameChangesNothing() {
        assertEquals(Change.None, StrictWait.choose(Setting(15), 15, 0))
        val pending = Setting(20, 10, 100)
        assertEquals(Change.None, StrictWait.choose(pending, 10, 50))
    }

    @Test
    fun goingBackUpCancelsAPendingShorterWait() {
        val pending = Setting(20, 10, 100)
        assertEquals(Change.Longer(Setting(20)), StrictWait.choose(pending, 20, 50))
        assertEquals(Change.Longer(Setting(20)), StrictWait.choose(pending, 20, 50))
    }

    @Test
    fun aDueShorterWaitIsTheCurrentOneWhenChoosingAgain() {
        val pending = Setting(20, 10, 100)
        // now past the start: 10 is in force, so asking for 15 is longer
        assertTrue(StrictWait.choose(pending, 15, 200) is Change.Longer)
        assertEquals(Change.None, StrictWait.choose(pending, 10, 200))
    }

    @Test
    fun wording() {
        assertEquals("Strict mode: wait lengthened to 20 min", StrictWait.longerLine(20))
        assertEquals("Strict mode: the wait will shorten to 10 min after the current 20 min", StrictWait.shorterLine(20, 10))
    }
}
