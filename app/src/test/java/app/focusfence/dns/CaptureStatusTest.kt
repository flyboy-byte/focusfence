package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureStatusTest {

    private val base = CaptureStatus.Inputs(
        screenshotsOn = true, supported = true, accessibilityOn = true, watchAll = false, watchedApps = 2,
        aiOn = true, lastShotAt = 0, lastPkg = null, lastLabel = null,
        lastScore = null, lastFlagged = false, taken = 0, flagged = 0, failed = 0, aiLoadFailed = false,
    )

    private fun d(i: CaptureStatus.Inputs) = CaptureStatus.describe(i, 1_000_000) { "2 min ago" }

    @Test
    fun blockersInFixOrder() {
        assertEquals(CaptureStatus.Level.BLOCKED, d(base.copy(supported = false)).level)
        assertEquals(CaptureStatus.Level.OFF, d(base.copy(screenshotsOn = false)).level)
        assertTrue(d(base.copy(accessibilityOn = false)).text.contains("accessibility"))
        assertTrue(d(base.copy(watchedApps = 0)).text.contains("choose at least one app"))
        // Accessibility is reported before the app list.
        assertTrue(d(base.copy(accessibilityOn = false, watchedApps = 0)).text.contains("accessibility"))
    }

    @Test
    fun allAppsModeNeedsNoChosenApps() {
        assertEquals(CaptureStatus.Level.WAITING, d(base.copy(watchAll = true, watchedApps = 0)).level)
    }

    @Test
    fun readyButNothingYet() {
        val s = d(base)
        assertEquals(CaptureStatus.Level.WAITING, s.level)
        assertTrue(s.text.contains("Nothing captured yet"))
    }

    @Test
    fun showsLastShotAndVerdict() {
        val s = d(base.copy(lastShotAt = 1, lastPkg = "com.android.chrome", lastLabel = "neutral", lastScore = 0.97, taken = 5))
        assertEquals(CaptureStatus.Level.WORKING, s.level)
        assertTrue(s.text, s.text.contains("2 min ago in com.android.chrome"))
        assertTrue(s.text, s.text.contains("Nothing found"))
        assertTrue("an unflagged label is never named", !s.text.contains("neutral"))
    }

    @Test
    fun aiOffOrBrokenIsSaid() {
        assertTrue(d(base.copy(lastShotAt = 1, aiOn = false, taken = 1)).text.contains("Flagging explicit pictures is off"))
        val broken = d(base.copy(lastShotAt = 1, aiLoadFailed = true, taken = 1))
        assertEquals(CaptureStatus.Level.WARNING, broken.level)
        assertTrue(broken.text.contains("failed to load"))
    }

    @Test
    fun aFlaggedShotNamesTheLabel() {
        val s = d(base.copy(lastShotAt = 1, lastLabel = "porn", lastScore = 0.9, lastFlagged = true, taken = 3, flagged = 1))
        assertEquals("a flag is a working capture", CaptureStatus.Level.WORKING, s.level)
        assertTrue(s.text, s.text.contains("was flagged: porn 90%"))
    }

    @Test
    fun failingBeforeAnySuccessIsNotWaiting() {
        val s = d(base.copy(failed = 3))
        assertEquals(CaptureStatus.Level.WARNING, s.level)
        assertTrue(s.text.contains("failing (3 attempts)"))
    }

    @Test
    fun allFailingWarns() {
        assertEquals(CaptureStatus.Level.WARNING, d(base.copy(lastShotAt = 1, taken = 0, failed = 4)).level)
    }

    @Test
    fun aMissingSecondModelIsAWarning() {
        val broken = d(base.copy(lastShotAt = 1, taken = 1, verifierFailed = true))
        assertEquals(CaptureStatus.Level.WARNING, broken.level)
        assert(broken.text.contains("second model"))
    }

    @Test fun wordsAndSecondModelEachSayTheirOwnState() {
        val ago = { _: Long -> "2 min ago" }
        assertNull(CaptureStatus.words(false, true, 5, "Browser", ago))
        assertTrue(CaptureStatus.words(true, false, 5, "Browser", ago)!!.contains("not being read"))
        assertEquals("Words: on, nothing read yet.", CaptureStatus.words(true, true, 0, null, ago))
        assertEquals("Words: last read 2 min ago in Browser.", CaptureStatus.words(true, true, 5, "Browser", ago))
        assertNull(CaptureStatus.secondOpinion(shotsOn = false, aiOn = true, failed = true))
        assertTrue(CaptureStatus.secondOpinion(true, true, true)!!.contains("not running"))
        assertTrue(CaptureStatus.secondOpinion(true, true, false)!!.contains("working"))
        assertTrue(CaptureStatus.secondOpinion(true, true, null)!!.contains("not needed yet"))
    }
}
