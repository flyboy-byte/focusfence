package app.focusfence.dns

import app.focusfence.dns.CapturePolicy.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePolicyTest {
    @Test
    fun matchRegionsToTheCapturedWindowCoordinates() {
        val window = ImageRegions.Box(120, 80, 520, 680)
        val picture = ImageRegions.Box(140, 200, 380, 450)
        assertEquals(listOf(ImageRegions.Box(20, 120, 260, 370)),
            CapturePolicy.windowRegions(window, 400, 600, listOf(picture)))
        assertEquals(emptyList<ImageRegions.Box>(), CapturePolicy.windowRegions(window, 1080, 2400, listOf(picture)))
        assertEquals(emptyList<ImageRegions.Box>(), CapturePolicy.windowRegions(null, 400, 600, listOf(picture)))
    }

    @Test
    fun captureScopeChangesWhenTheWindowOrGenerationChanges() {
        val original = CapturePolicy.window("test.app", "test.app", 4, 1)
        assertEquals(CapturePolicy.Window(1, 4), original)
        assertEquals(null, CapturePolicy.window("test.app", "other.app", 5, 1))
        assertEquals(null, CapturePolicy.window("test.app", null, null, 1))
        assertEquals(false, original == CapturePolicy.window("test.app", "test.app", 5, 1))
        assertEquals(false, original == CapturePolicy.window("test.app", "test.app", 4, 2))
    }


    @Test fun intervalStaysWithinBoundsAndCentersOnTarget() {
        val lo = CapturePolicy.nextDueAt(0, Level.STANDARD, 0.0)
        val hi = CapturePolicy.nextDueAt(0, Level.STANDARD, 0.999999)
        val mid = CapturePolicy.nextDueAt(0, Level.STANDARD, 0.5)
        assertEquals(Level.STANDARD.minMs, lo)                 // floor at rnd=0
        assertTrue(hi <= 2 * Level.STANDARD.targetMs - Level.STANDARD.minMs)
        assertEquals(Level.STANDARD.targetMs, mid)             // mean at rnd=0.5
    }

    @Test fun clampsOutOfRangeRandom() {
        assertEquals(Level.LOW.minMs, CapturePolicy.nextDueAt(0, Level.LOW, -1.0))
    }

    @Test fun capturesOnlyWhenForegroundScreenOnAndDue() {
        val due = 1000L
        assertTrue(CapturePolicy.shouldCapture(true, true, 1000, due))
        assertFalse(CapturePolicy.shouldCapture(true, true, 999, due))   // not due
        assertFalse(CapturePolicy.shouldCapture(false, true, 2000, due)) // not watched
        assertFalse(CapturePolicy.shouldCapture(true, false, 2000, due)) // screen off
    }

    @org.junit.Test
    fun unchangedScreensAreCapturedLessOftenUpToFourTimesTheGap() {
        val l = CapturePolicy.Level.STANDARD
        val base = CapturePolicy.nextDueAt(0, l, 0.5)
        org.junit.Assert.assertEquals(base, CapturePolicy.nextDueAt(0, l, 0.5, sameStreak = 0))
        org.junit.Assert.assertEquals(2 * base, CapturePolicy.nextDueAt(0, l, 0.5, sameStreak = 1))
        org.junit.Assert.assertEquals(4 * base, CapturePolicy.nextDueAt(0, l, 0.5, sameStreak = 2))
        org.junit.Assert.assertEquals("capped", 4 * base, CapturePolicy.nextDueAt(0, l, 0.5, sameStreak = 9))
    }
}
