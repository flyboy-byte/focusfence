package app.focusfence.dns

import app.focusfence.dns.Incident.Level
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plan 21, R5: runs of captures through the real [FlagPolicy] and [Incident], the two things that decide whether a
 * partner is interrupted. Synthetic findings only. A case that alerts on something doubtful is written down as such, so
 * a policy change shows up here.
 */
class SequenceTest {
    private val policy = FlagPolicy()
    private val incidents = Incident()
    private val app = "app.example"

    private val weak = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", 0.45)
    private val sure = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", 0.80)
    private val nothing = BodyCheck.Result(BodyCheck.Kind.NONE, null, 0.0)

    private fun at(seconds: Int, body: BodyCheck.Result?, hash: Long? = 0L, score: Double = 0.5,
                   tier: SiteTier.Tier = SiteTier.Tier.STANDARD, rawHit: Boolean = false, ver: Double? = null): Level {
        val now = 1_000_000L + seconds * 1_000L
        val why = policy.decide(app, body, score, score, rawHit, now, tier)
        return incidents.level(app, why, hash, now, body?.kind, ver).also { if (it == Level.ALERT) incidents.told(app, hash, now) }
    }

    @Test fun persistentWeakPictureNeverAlerts() {
        val seen = (0 until 20).map { at(it * 4, weak) }
        assertEquals(0, seen.count { it == Level.ALERT })
        assertEquals(Level.RECHECK, seen[0])
        assertEquals(Level.QUIET, seen[1])
    }

    @Test fun unrelatedNextPictureIsStillOnlyQuiet() {
        assertEquals(Level.RECHECK, at(0, weak, hash = 0L))
        assertEquals(Level.QUIET, at(4, weak, hash = -1L))
    }

    @Test fun navigatingAwayDropsTheHold() {
        assertEquals(Level.RECHECK, at(0, weak))
        assertEquals(Level.NOTHING, at(4, nothing))
        assertEquals(Level.RECHECK, at(8, weak))
    }

    @Test fun lostRecheckExpires() {
        assertEquals(Level.RECHECK, at(0, weak))
        assertEquals(Level.RECHECK, at(31, weak))
    }

    @Test fun sureSceneAlertsOnceThenAgainOnANewOne() {
        assertEquals(Level.ALERT, at(0, sure, hash = 0L))
        assertEquals(Level.SAME_SCENE, at(60, sure, hash = 0L))
        assertEquals(Level.ALERT, at(120, sure, hash = -1L))
    }

    @Test fun uncomparablePictureIsNews() {
        assertEquals(Level.ALERT, at(0, sure, hash = null))
        assertEquals(Level.ALERT, at(60, sure, hash = null))
    }

    @Test fun tierStopsAWeakFindingFromBeingHeld() {
        assertEquals(Level.NOTHING, at(0, weak, tier = SiteTier.Tier.GAMES))
        assertEquals(Level.RECHECK, at(4, weak))
    }

    /** Words just read: a picture with no body finding is quiet (the words alerted already); one with nudity alerts. */
    @Test fun recentWordsAloneAreQuiet() {
        policy.noteStrongSignal(app, 1_000_000L)
        assertEquals(Level.QUIET, at(10, nothing, score = 0.4))
        assertEquals(Level.ALERT, at(20, weak, hash = -1L, score = 0.4))
        assertEquals(FlagPolicy.WORDS_LABEL, FlagPolicy.partnerLabel(nothing, "porn", 0.4, "context").text)
        assertEquals(Level.NOTHING, at(181, nothing, hash = -1L, score = 0.4))
    }

    /** With no body model nothing alerts on the first model's word: unchecked is not more certain. */
    @Test fun missingBodyModelIsQuiet() {
        assertEquals(Level.QUIET, at(0, null, score = 0.95, rawHit = true))
        assertEquals("${FlagPolicy.UNCHECKED_LABEL} (porn)", FlagPolicy.partnerLabel(null, "porn", 0.95, "strong").text)
    }

    @Test fun secondModelDisagreeingMakesItQuiet() {
        assertEquals(Level.QUIET, at(0, sure, ver = 0.2))
        assertEquals(Level.ALERT, at(10, sure, hash = -1L, ver = 0.9))
        assertEquals(Level.ALERT, at(20, sure, hash = 1L shl 40, ver = null))
    }

    @Test fun wordsLabelCarriesNoPercentage() {
        assertEquals("explicit words on screen, sent automatically", AutoShare.sentText(FlagPolicy.WORDS_LABEL, 0))
    }
}
