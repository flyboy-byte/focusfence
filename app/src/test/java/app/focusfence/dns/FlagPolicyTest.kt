package app.focusfence.dns

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class FlagPolicyTest {
    private val min = 60_000L

    @Test
    fun loneModerateHitIsHeldBack() {
        // the 2026-11-20 false positive: porn 0.82, nothing else going on
        assertNull(FlagPolicy().onRawHit("photos", 0.82, 0))
    }

    @Test
    fun veryStrongScoreFlagsAlone() {
        assertEquals(FlagPolicy.Why.STRONG, FlagPolicy().onRawHit("browser", 0.93, 0))
    }

    @Test
    fun secondHitInSameAppWithinWindowIsPersistent() {
        val p = FlagPolicy()
        assertNull(p.onRawHit("browser", 0.80, 0))
        assertEquals(FlagPolicy.Why.PERSISTENT, p.onRawHit("browser", 0.72, 2 * min))
    }

    @Test
    fun persistenceNeedsTheSameAppAndTheWindow() {
        val p = FlagPolicy()
        assertNull(p.onRawHit("browser", 0.80, 0))
        assertNull(p.onRawHit("photos", 0.80, min))          // different app
        assertNull(p.onRawHit("browser", 0.80, 10 * min))    // first hit is too old
    }

    @Test
    fun adultWordsOnScreenCorroborateAMiddlingScore() {
        val p = FlagPolicy()
        p.noteSignal("browser", 0)
        assertEquals(FlagPolicy.Why.CORROBORATED, p.onRawHit("browser", 0.76, min))
    }

    @Test
    fun corroborationNeedsRecentSignalSameAppAndARealScore() {
        val p = FlagPolicy()
        p.noteSignal("browser", 0)
        assertNull(p.onRawHit("browser", 0.71, min))         // below the corroborated floor
        assertNull(FlagPolicy().apply { noteSignal("browser", 0) }.onRawHit("photos", 0.80, min)) // other app
        assertNull(FlagPolicy().apply { noteSignal("browser", 0) }.onRawHit("browser", 0.80, 10 * min)) // stale
    }

    @Test
    fun clockGoingBackwardsDoesNotCountAsPersistence() {
        val p = FlagPolicy()
        assertNull(p.onRawHit("browser", 0.80, 10 * min))
        assertNull(p.onRawHit("browser", 0.80, 9 * min))
    }

    @Test
    fun alertLevelWordsLowerThePictureBar() {
        val p = FlagPolicy()
        assertFalse(p.contextFlag("browser", 0.41, false, min))      // no words yet
        p.noteStrongSignal("browser", 0)
        assertTrue(p.inContext("browser", min))
        assertTrue(p.contextFlag("browser", 0.41, false, min))       // a cover at 0.41 next to explicit words
        assertTrue(p.contextFlag("browser", 0.10, true, min))        // found suggestive
        assertFalse(p.contextFlag("browser", 0.20, false, min))      // still needs a real score
        assertFalse(p.contextFlag("photos", 0.41, false, min))       // other app
        assertFalse(p.contextFlag("browser", 0.41, false, 10 * min)) // stale
        assertFalse(FlagPolicy().apply { noteSignal("browser", 0) }.inContext("browser", min)) // weak words don't count
    }

    @Test
    fun coveredPartsAloneAreNeverAFlag() {
        val p = FlagPolicy()
        val covered = BodyCheck.Result(BodyCheck.Kind.SUGGESTIVE, "FEMALE_BREAST_COVERED", 0.9)
        assertNull(p.decide("app", covered, 0.99, 1.0, true, 0))
        // Again at once, the same: persistence doesn't count what the body check saw as covered.
        assertNull(p.decide("app", covered, 0.99, 1.0, true, 1000))
    }

    @Test
    fun coveredPartsRightAfterExplicitWordsAreAFlag() {
        val p = FlagPolicy()
        val covered = BodyCheck.Result(BodyCheck.Kind.SUGGESTIVE, "FEMALE_BREAST_COVERED", 0.5)
        p.noteStrongSignal("app", 0)
        assertEquals("context", p.decide("app", covered, 0.31, 0.31, false, 1000))
        assertNull(p.decide("other", covered, 0.31, 0.31, false, 1000))
        assertNull(p.decide("app", covered, 0.31, 0.31, false, FlagPolicy.WINDOW_MS + 1))
    }

    @Test
    fun nudityIsAFlagAndNothingFoundIsNot() {
        val p = FlagPolicy()
        val nude = BodyCheck.Result(BodyCheck.Kind.NUDITY, "BUTTOCKS_EXPOSED", 0.4)
        assertEquals("body", p.decide("app", nude, 0.31, 0.31, false, 0))
        assertNull(p.decide("app", BodyCheck.Result(BodyCheck.Kind.NONE), 0.99, 0.99, true, 0))
        // No body check at all: the old rules decide.
        assertEquals("strong", p.decide("app", null, 0.95, 0.95, true, 0))
    }

    @Test
    fun partnersAreToldWhatTheBodyCheckFound() {
        val covered = BodyCheck.Result(BodyCheck.Kind.SUGGESTIVE, "FEMALE_BREAST_COVERED", 0.516)
        assertEquals(FlagPolicy.Label("suggestive", 52), FlagPolicy.partnerLabel(covered, "porn", 0.8))
        val nude = BodyCheck.Result(BodyCheck.Kind.NUDITY, "BUTTOCKS_EXPOSED", 0.48)
        assertEquals(FlagPolicy.Label("buttocks exposed", 48), FlagPolicy.partnerLabel(nude, "porn", 0.8))
        assertEquals(FlagPolicy.Label("porn", 95), FlagPolicy.partnerLabel(null, "porn", 0.95))
    }
}
