package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BodyCheckTest {
    private val anchors = 5
    private fun output(vararg hits: Triple<String, Int, Float>): FloatArray {
        val out = FloatArray((4 + BodyCheck.LABELS.size) * anchors)
        // Each anchor its own small box, apart from the others, so overlap removal leaves them all.
        for (a in 0 until anchors) { out[a] = 30f + 60f * a; out[anchors + a] = 50f; out[2 * anchors + a] = 40f; out[3 * anchors + a] = 40f }
        for ((label, anchor, score) in hits) out[(4 + BodyCheck.LABELS.indexOf(label)) * anchors + anchor] = score
        return out
    }

    @Test
    fun aFaceOrFeetIsNotAConfirmation() {
        // A face and nothing else.
        val best = BodyCheck.best(output(Triple("FACE_FEMALE", 2, 0.78f), Triple("FEET_EXPOSED", 1, 0.9f)), anchors)
        assertEquals(0.78, best.getValue("FACE_FEMALE"), 1e-6)
        assertNull(BodyCheck.confirm(best))
        assertEquals("none found", BodyCheck.summary(best))
    }

    @Test
    fun theStrongestExplicitPartOverTheBarConfirms() {
        val best = BodyCheck.best(output(
            Triple("FEMALE_BREAST_EXPOSED", 0, 0.30f), Triple("FEMALE_BREAST_EXPOSED", 4, 0.82f),
            Triple("BUTTOCKS_EXPOSED", 3, 0.5f),
        ), anchors)
        assertEquals("FEMALE_BREAST_EXPOSED" to 0.82, BodyCheck.confirm(best)?.let { it.first to Math.round(it.second * 100) / 100.0 })
        assertEquals("FEMALE_BREAST_EXPOSED 82%", BodyCheck.summary(best))
    }

    @Test
    fun justUnderTheBarIsNotEnough() {
        assertNull(BodyCheck.confirm(BodyCheck.best(output(Triple("MALE_GENITALIA_EXPOSED", 0, 0.29f)), anchors)))
    }

    @Test
    fun theReviewCardSaysWhatTheBodyCheckFound() {
        val none = BodyCheck.best(output(Triple("FACE_MALE", 0, 0.8f)), anchors)
        assertEquals("porn 83% · neutral 7%\nbody check: nothing exposed", ReviewPolicy.breakdown("porn=0.83,neutral=0.07," + BodyCheck.compact(none)))
        val hit = BodyCheck.best(output(Triple("BUTTOCKS_EXPOSED", 0, 0.66f)), anchors)
        assertEquals("porn 90%\nbody check: buttocks exposed 66%", ReviewPolicy.breakdown("porn=0.9," + BodyCheck.compact(hit)))
        // The compact form must survive being part of a file name.
        val name = ReviewPolicy.fileName(ReviewPolicy.Entry(1, "com.x", "porn", 90, "porn=0.9," + BodyCheck.compact(hit)))
        assertEquals("porn=0.9,body.BUTTOCKS_EXPOSED=0.660", ReviewPolicy.parse(name)?.scores)
    }

    @Test
    fun lingerieIsSuggestiveNudityStillWinsAndFacesAreNeither() {
        val bra = BodyCheck.best(output(Triple("FEMALE_BREAST_COVERED", 1, 0.62f), Triple("FACE_FEMALE", 0, 0.9f)), anchors)
        assertEquals(BodyCheck.Kind.SUGGESTIVE, BodyCheck.classify(bra).kind)
        assertNull(BodyCheck.confirm(bra)) // never a partner flag or an automatic send
        assertEquals("suggestive: FEMALE_BREAST_COVERED 62%", BodyCheck.summary(bra))
        assertEquals("sexy 70%\nbody check: suggestive (female breast covered 62%)", ReviewPolicy.breakdown("sexy=0.7," + BodyCheck.compact(bra)))

        val both = BodyCheck.best(output(Triple("BUTTOCKS_COVERED", 1, 0.9f), Triple("FEMALE_BREAST_EXPOSED", 2, 0.5f)), anchors)
        assertEquals(BodyCheck.Kind.NUDITY, BodyCheck.classify(both).kind)

        // A face, with a covered-part score near zero.
        val face = BodyCheck.best(output(Triple("FACE_FEMALE", 0, 0.78f), Triple("FEMALE_BREAST_COVERED", 3, 0.01f)), anchors)
        assertEquals(BodyCheck.Kind.NONE, BodyCheck.classify(face).kind)
    }

    @Test
    fun suggestiveGoesInTheReportNotAsAnAlert() {
        val f = LogEvents.service(1, "monitor", "suggestive", "Instagram")
        assertEquals("Possibly suggestive picture (covered body parts) in Instagram", Digest.alertText(f))
        assertNull(Digest.urgentText(f))
    }

    @Test
    fun aWomanInThePictureRatesItSlightlyHigher() {
        val woman = mapOf("FACE_FEMALE" to 0.62, "FACE_MALE" to 0.05)
        val man = mapOf("FACE_MALE" to 0.70, "FACE_FEMALE" to 0.10)
        org.junit.Assert.assertEquals(0.41, BodyCheck.judged(0.41, woman), 1e-9)
        org.junit.Assert.assertEquals(0.41, BodyCheck.judged(0.41, man), 1e-9)
        org.junit.Assert.assertEquals(0.41, BodyCheck.judged(0.41, null), 1e-9) // body check didn't run
        org.junit.Assert.assertEquals(0.95, BodyCheck.judged(0.95, woman), 1e-9)
        // Never a nudity finding on its own.
        org.junit.Assert.assertEquals(BodyCheck.Kind.NONE, BodyCheck.classify(woman).kind)
    }

    @Test
    fun anAnchorCountsOnlyForItsWinningLabel() {
        val out = output(Triple("FEMALE_BREAST_COVERED", 0, 0.8f), Triple("FEMALE_BREAST_EXPOSED", 0, 0.5f))
        assertEquals(0.0, BodyCheck.best(out, anchors).getValue("FEMALE_BREAST_EXPOSED"), 1e-6)
        assertEquals(0.5, BodyCheck.bestRaw(out, anchors).getValue("FEMALE_BREAST_EXPOSED"), 1e-6)
    }

    @Test
    fun ofOverlappingBoxesOnlyTheStrongestStays() {
        val out = output(Triple("BUTTOCKS_EXPOSED", 0, 0.9f), Triple("BUTTOCKS_COVERED", 1, 0.6f), Triple("FACE_FEMALE", 2, 0.5f))
        fun box(anchor: Int, x: Float) { out[anchor] = x; out[anchors + anchor] = 50f; out[2 * anchors + anchor] = 40f; out[3 * anchors + anchor] = 40f }
        box(0, 50f); box(1, 52f); box(2, 200f)
        assertEquals(listOf("BUTTOCKS_EXPOSED", "FACE_FEMALE"), BodyCheck.detections(out, anchors).map { it.label })
    }
}
