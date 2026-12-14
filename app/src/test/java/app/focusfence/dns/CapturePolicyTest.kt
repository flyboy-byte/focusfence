package app.focusfence.dns

import app.focusfence.dns.CapturePolicy.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePolicyTest {
    @Test fun aSkippedTimerKeepsTheReleasedRetryDelay() {
        val now = 30_000L
        val retry = CapturePolicy.retryTimerAt(now)
        assertFalse(CapturePolicy.shouldCapture(true, true, now + 1_000, retry))
        assertFalse(CapturePolicy.shouldCapture(true, true, now + 14_999, retry))
        assertTrue(CapturePolicy.shouldCapture(true, true, now + 15_000, retry))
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

    @Test
    fun appTypesDifferByAtMostFiveSeconds() {
        fun gap(g: WatchScope.Group, streak: Int = 0) = CapturePolicy.nextDueAt(0L, CapturePolicy.Level.STANDARD, 0.5, streak, g)
        for (g in listOf(WatchScope.Group.BROWSERS, WatchScope.Group.VIDEO, WatchScope.Group.IMAGES, WatchScope.Group.SOCIAL)) {
            assertEquals(55_000L, gap(g))
        }
        assertEquals(60_000L, gap(WatchScope.Group.OTHER))
        assertEquals(65_000L, gap(WatchScope.Group.GAMES))
        assertEquals(235_000L, gap(WatchScope.Group.BROWSERS, streak = 2)) // four times 60 s, still 5 s sooner
    }

    @Test fun filterOffChecksThreeTimesAsOftenWithAFloor() {
        val l = CapturePolicy.Level.STANDARD
        val normal = CapturePolicy.nextDueAt(0L, l, 0.5)
        assertEquals(normal / CapturePolicy.FILTER_OFF_DIVISOR, CapturePolicy.nextDueAt(0L, l, 0.5, filterOff = true))
        assertEquals(CapturePolicy.FILTER_OFF_FLOOR_MS, CapturePolicy.nextDueAt(0L, CapturePolicy.Level.VERY_HIGH, 0.0, filterOff = true))
    }

    @Test fun levelsGetFasterInOrder() {
        val t = CapturePolicy.Level.values().map { it.targetMs }
        assertEquals(t.sortedDescending(), t)
        assertEquals(60_000L, CapturePolicy.Level.STANDARD.targetMs)
    }

}
