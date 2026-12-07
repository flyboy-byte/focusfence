package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlankShotTest {
    @Test
    fun oneShadeIsFlat() {
        assertTrue(BlankShot.flat(IntArray(1000)))
        assertTrue(BlankShot.flat(IntArray(1000) { 250 + it % 3 }))
        assertTrue("a stray pixel or two", BlankShot.flat(IntArray(1000) { if (it == 7) 255 else 0 }))
    }

    @Test
    fun textOnADarkPageIsNot() {
        assertFalse(BlankShot.flat(IntArray(1000) { if (it % 100 == 0) 200 else 18 }))
        assertFalse(BlankShot.flat(IntArray(1000) { it % 256 }))
        assertFalse(BlankShot.flat(IntArray(0)))
    }

    @Test
    fun needsTwoInARowFromOneApp() {
        val s = BlankShot.Streak()
        assertFalse(s.confirmed("a", true))
        assertTrue(s.confirmed("a", true))
        assertFalse(s.confirmed("a", false))
        assertFalse(s.confirmed("a", true))
        assertFalse("another app starts over", s.confirmed("b", true))
        assertFalse(s.confirmed("a", true))
    }

    @Test
    fun partnersReadItInTheReportOnly() {
        val f = mapOf<String, Any?>("type" to LogEvents.TYPE_SERVICE, "comp" to "monitor", "state" to "blind", "detail" to "Example Browser")
        assertEquals("Screen checks couldn't see Example Browser, which blocks screenshots", Digest.alertText(f))
        assertEquals(null, Digest.urgentText(f))
    }

    @Test
    fun theChecksScreenSaysWhichApp() {
        val i = CaptureStatus.Inputs(true, true, true, true, 0, true, 0, null, null, null, false, 0, 0, 0, false, blindApp = "Example Browser")
        val s = CaptureStatus.describe(i, 1) { "now" }
        assertTrue(s.text, s.text.startsWith("Example Browser blocks screenshots"))
        assertEquals(CaptureStatus.Level.WORKING, s.level)
        val later = CaptureStatus.describe(i.copy(lastShotAt = 1, taken = 3), 2) { "now" }
        assertTrue(later.text, later.text.contains("Example Browser blocks screenshots"))
    }
}
