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
    fun coveredPartsOnAHighScoringPictureFlagOnlyWhenTheSecondLookFindsThemToo() {
        val p = FlagPolicy()
        val covered = BodyCheck.Result(BodyCheck.Kind.SUGGESTIVE, "FEMALE_BREAST_COVERED", 0.9)
        assertEquals(FlagPolicy.RECHECK, p.decide("app", covered, 0.50, FlagPolicy.SUGGESTIVE_FLAG, true, 0))
        assertEquals("repeat", p.decide("app", covered, 0.50, 0.50, true, FlagPolicy.RECHECK_MS))
        // Under the bar with no explicit words before it: a report line only, nothing held.
        assertNull(p.decide("app", covered, 0.49, 0.49, false, 60_000))
        assertNull(p.decide("app", covered, 0.49, 0.49, false, 61_000))
    }

    @Test
    fun aTierStopsWeakFindingsFromBeingHeldOrRepeated() {
        // Plan 20: on YouTube a weak match held across a still video scene was a "repeat" flag; now it never counts.
        val p = FlagPolicy()
        val weak = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", 0.38)
        val yt = SiteTier.Tier.YOUTUBE
        assertNull(p.decide("b", weak, 0.85, 0.85, true, 0, yt))
        assertFalse(p.holding("b", 1))
        assertNull(p.decide("b", weak, 0.85, 0.85, true, FlagPolicy.RECHECK_MS, yt))
        // Today's rules elsewhere: held, then a repeat.
        assertEquals(FlagPolicy.RECHECK, p.decide("r", weak, 0.85, 0.85, true, 0))
        assertEquals("repeat", p.decide("r", weak, 0.85, 0.85, true, FlagPolicy.RECHECK_MS))
        // Over the tier's bar it is held as before; sure nudity flags at once in every tier.
        val mid = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", 0.52)
        assertEquals(FlagPolicy.RECHECK, p.decide("b", mid, 0.85, 0.85, true, 10_000, yt))
        val sure = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", 0.70)
        assertEquals("body", p.decide("g", sure, 0.85, 0.85, true, 0, SiteTier.Tier.GAMES))
        // Suggestive doesn't flag on YouTube.
        val covered = BodyCheck.Result(BodyCheck.Kind.SUGGESTIVE, "FEMALE_BREAST_COVERED", 0.9)
        assertNull(p.decide("y", covered, 0.6, 0.6, true, 0, yt))
    }

    @Test
    fun wordsInContextStillLowerTheBarInEveryTier() {
        val p = FlagPolicy()
        p.noteStrongSignal("b", 0)
        val covered = BodyCheck.Result(BodyCheck.Kind.SUGGESTIVE, "FEMALE_BREAST_COVERED", 0.5)
        assertEquals("context", p.decide("b", covered, 0.2, 0.2, false, 1_000, SiteTier.Tier.YOUTUBE))
    }

    @Test
    fun aOneFrameFindingIsDropped() {
        // A moving picture misread once: the next look finds nothing, so nothing goes to partners.
        val p = FlagPolicy()
        val nude = BodyCheck.Result(BodyCheck.Kind.NUDITY, "BUTTOCKS_EXPOSED", 0.48)
        val none = BodyCheck.Result(BodyCheck.Kind.NONE)
        assertEquals(FlagPolicy.RECHECK, p.decide("call", nude, 0.87, 0.87, true, 0))
        assertNull(p.decide("call", none, 0.43, 0.43, false, FlagPolicy.RECHECK_MS))
        // The hold was used up: a later single hit starts over instead of confirming.
        assertEquals(FlagPolicy.RECHECK, p.decide("call", nude, 0.87, 0.87, true, 20_000))
    }

    @Test
    fun aHeldFindingKeepsTheNextCaptureFromSkippingTheModels() {
        val p = FlagPolicy()
        val nude = BodyCheck.Result(BodyCheck.Kind.NUDITY, "BUTTOCKS_EXPOSED", 0.48)
        assertFalse(p.holding("app", 0))
        assertEquals(FlagPolicy.RECHECK, p.decide("app", nude, 0.8, 0.8, true, 0))
        assertTrue(p.holding("app", 9_000))
        assertFalse(p.holding("other", 9_000))
        assertFalse(p.holding("app", FlagPolicy.RECHECK_WINDOW_MS + 1))
        // The next capture settles it either way.
        assertEquals("repeat", p.decide("app", nude, 0.8, 0.8, true, 9_000))
        assertFalse(p.holding("app", 9_001))
    }

    @Test
    fun aSecondLookTooLateOrInAnotherAppDoesNotConfirm() {
        val p = FlagPolicy()
        val nude = BodyCheck.Result(BodyCheck.Kind.NUDITY, "BUTTOCKS_EXPOSED", 0.48)
        assertEquals(FlagPolicy.RECHECK, p.decide("a", nude, 0.8, 0.8, true, 0))
        assertEquals(FlagPolicy.RECHECK, p.decide("b", nude, 0.8, 0.8, true, 1000))
        assertEquals(FlagPolicy.RECHECK, p.decide("a", nude, 0.8, 0.8, true, FlagPolicy.RECHECK_WINDOW_MS + 1))
    }

    @Test
    fun sureNudityFlagsAtOnce() {
        val p = FlagPolicy()
        val nude = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", FlagPolicy.SURE)
        assertEquals("body", p.decide("app", nude, 0.31, 0.31, false, 0))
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
        assertEquals(FlagPolicy.RECHECK, p.decide("app", nude, 0.31, 0.31, false, 0))
        assertEquals("repeat", p.decide("app", nude, 0.31, 0.31, false, 1000))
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
        assertEquals(FlagPolicy.Label("not checked for nudity (porn)", 95), FlagPolicy.partnerLabel(null, "porn", 0.95))
    }
}
