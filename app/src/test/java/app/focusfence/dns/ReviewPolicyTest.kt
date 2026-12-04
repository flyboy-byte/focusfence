package app.focusfence.dns

import app.focusfence.dns.ReviewPolicy.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPolicyTest {
    @Test fun keepsWhatWasFlaggedAndWhatTheBodyCheckMatched() {
        val nude = BodyCheck.Kind.NUDITY
        val covered = BodyCheck.Kind.SUGGESTIVE
        assertTrue(ReviewPolicy.shouldKeep(true, 0.50, 50, false, covered))
        assertTrue(ReviewPolicy.shouldKeep(true, 0.82, 50, false, nude))
        assertFalse(ReviewPolicy.shouldKeep(true, 0.49, 50, false, covered))
        // A high first-model score with nothing found, or no body check, isn't worth a card.
        assertFalse(ReviewPolicy.shouldKeep(true, 0.99, 50, false, BodyCheck.Kind.NONE))
        assertFalse(ReviewPolicy.shouldKeep(true, 0.99, 50, false, null))
        // A flag is listed whatever its score.
        assertTrue(ReviewPolicy.shouldKeep(true, 0.20, 50, true, nude))
        assertFalse(ReviewPolicy.shouldKeep(false, 0.99, 50, true, nude))
        assertFalse(ReviewPolicy.shouldKeep(true, null, 50, true, nude))
    }

    @Test fun aCardSaysWhetherItWentToPartners() {
        val whole = mapOf("neutral" to 0.88, "porn" to 0.06)
        assertEquals(true, ReviewPolicy.queued(ReviewPolicy.cardScores(whole, null, null, true)))
        assertEquals(false, ReviewPolicy.queued(ReviewPolicy.cardScores(whole, null, null, false)))
        assertNull(ReviewPolicy.queued("neutral=0.880,porn=0.060"))
    }

    @Test fun aCardThatDidNotFlagHasNoLabelAndSaysNothingWasSent() {
        val whole = mapOf("neutral" to 0.10, "porn" to 0.84)
        val body = mapOf("FEMALE_BREAST_EXPOSED" to 0.38)
        val quiet = Entry(1, "p", "porn", 84, ReviewPolicy.cardScores(whole, null, body, queued = false, flagged = false))
        assertEquals(ReviewPolicy.Status.NOT_FLAGGED, ReviewPolicy.status(quiet.scores))
        assertNull(ReviewPolicy.title(quiet))
        // A flag is titled with what partners were told: the body check's finding, not the first model's word.
        val sent = Entry(1, "p", "porn", 84, ReviewPolicy.cardScores(whole, null, body, queued = true, flagged = true))
        assertEquals(ReviewPolicy.Status.QUEUED, ReviewPolicy.status(sent.scores))
        assertEquals("female breast exposed" to 38, ReviewPolicy.title(sent))
        val covered = mapOf("FEMALE_BREAST_COVERED" to 0.64)
        assertEquals("suggestive" to 64,
            ReviewPolicy.title(Entry(1, "p", "porn", 84, ReviewPolicy.cardScores(whole, null, covered, true, true))))
        // Flagged with no server: nothing went.
        assertEquals(ReviewPolicy.Status.FLAGGED_NOT_SENT, ReviewPolicy.status(ReviewPolicy.cardScores(whole, null, body, false, true)))
        // Older cards keep the first model's word.
        val old = Entry(1, "p", "porn", 84, ReviewPolicy.cardScores(whole, null, body, false))
        assertEquals(ReviewPolicy.Status.UNKNOWN, ReviewPolicy.status(old.scores))
        assertEquals("porn" to 84, ReviewPolicy.title(old))
        // The flag marker isn't shown as a score.
        assertFalse(ReviewPolicy.breakdown(sent.scores).contains("f "))
    }

    @Test fun fileNameRoundTripsEvenWithUnderscoresInPackage() {
        val e = Entry(1795000000000, "com.some_app.x", "porn", 82)
        assertEquals(e, ReviewPolicy.parse(ReviewPolicy.fileName(e)))
    }

    @Test fun parseRejectsStrangers() {
        assertNull(ReviewPolicy.parse("notes.txt"))
        assertNull(ReviewPolicy.parse("a~b.jpg"))
        assertNull(ReviewPolicy.parse("x~pkg~porn~82.jpg"))
    }

    @Test fun pruneRemovesExpiredJunkAndOverflowOldestFirst() {
        val now = 10_000_000L
        fun n(t: Long) = ReviewPolicy.fileName(Entry(t, "p", "porn", 60))
        val old = n(now - 1000 - 5000)
        val a = n(now - 100); val b = n(now - 200); val c = n(now - 300)
        val out = ReviewPolicy.toPrune(listOf(old, a, b, c, "junk.tmp"), now, maxAgeMs = 5000, maxCount = 2)
        assertEquals(setOf(old, c, "junk.tmp"), out.toSet())
    }

    @Test fun theBreakdownBelongsToTheSameInputAsTheHeadline() {
        val whole = mapOf("neutral" to 0.88, "porn" to 0.06)
        val part = mapOf("neutral" to 0.20, "porn" to 0.72)
        val fromPart = ReviewPolicy.cardScores(whole, part, null, false)
        assertEquals("part of the screen: porn 72% · neutral 20%", ReviewPolicy.breakdown(fromPart))
        assertEquals("neutral 88% · porn 6%", ReviewPolicy.breakdown(ReviewPolicy.cardScores(whole, null, null, false)))
        val e = Entry(5, "p", "porn", 72, ReviewPolicy.cardScores(whole, part, mapOf("FACE_FEMALE" to 0.9), true))
        assertEquals(e, ReviewPolicy.parse(ReviewPolicy.fileName(e)))
        assertEquals("part of the screen: porn 72% · neutral 20%\nbody check: nothing exposed", ReviewPolicy.breakdown(e.scores))
    }

    @Test fun scoresRoundTripAndBreakdownSortsHighestFirst() {
        val e = Entry(5, "p", "porn", 82, "neutral=0.075,porn=0.824,drawings=0.054")
        assertEquals(e, ReviewPolicy.parse(ReviewPolicy.fileName(e)))
        assertEquals("porn 82% · neutral 8% · drawings 5%", ReviewPolicy.breakdown(e.scores))
        assertEquals("", ReviewPolicy.breakdown(""))
    }

    @Test
    fun aCardKeepsWhichShareItStartedAndOldCardsHaveNone() {
        val whole = mapOf("porn" to 0.9)
        val card = ReviewPolicy.cardScores(whole, null, null, queued = true, flagged = true, shareId = "1700000000000-ab12")
        assertEquals("1700000000000-ab12", ReviewPolicy.shareId(card))
        assertEquals(null, ReviewPolicy.shareId(ReviewPolicy.cardScores(whole, null, null, queued = true)))
        assertEquals(false, ReviewPolicy.breakdown(card).contains("1700"))
    }

    @Test
    fun aCardSaysWhyAndWhetherAnythingNewWasSent() {
        val whole = mapOf("porn" to 0.9)
        val quiet = ReviewPolicy.cardScores(whole, null, null, queued = false, flagged = false, why = "repeat")
        assertEquals(ReviewPolicy.Status.UNCERTAIN, ReviewPolicy.status(quiet))
        assertEquals(ReviewPolicy.Reason.SEEN_TWICE, ReviewPolicy.reason(quiet))
        val again = ReviewPolicy.cardScores(whole, null, null, queued = false, flagged = true, why = "body", sameScene = true)
        assertEquals(ReviewPolicy.Status.SAME_SCENE, ReviewPolicy.status(again))
        assertEquals(ReviewPolicy.Reason.SURE_NUDITY, ReviewPolicy.reason(again))
        assertEquals(false, ReviewPolicy.breakdown(again).contains("body"))
    }

    @Test fun aCardHeldBackByTheSecondCheckSaysWhy() {
        val held = ReviewPolicy.cardScores(mapOf("porn" to 0.8), null, null, queued = false, flagged = false, why = "body",
            second = ReviewPolicy.Second.DISAGREED)
        org.junit.Assert.assertEquals(ReviewPolicy.Second.DISAGREED, ReviewPolicy.second(held))
        org.junit.Assert.assertEquals(ReviewPolicy.Status.UNCERTAIN, ReviewPolicy.status(held))
        org.junit.Assert.assertFalse(ReviewPolicy.breakdown(held).contains("v "))
        org.junit.Assert.assertNull(ReviewPolicy.second(ReviewPolicy.cardScores(mapOf("porn" to 0.8), null, null, false, false, why = "repeat")))
    }
}
