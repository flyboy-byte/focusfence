package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plan 21 (DETECTION.md, NudeNet post-processing parity): [BodyCheck.detections] keeps what NudeNet v3's reference
 * code keeps with OpenCV's NMSBoxes, on random outputs. The reference stops at 0.25; this app keeps weaker boxes for
 * the logs, which can't suppress a stronger one, so only boxes at 0.25 or more are compared.
 */
class BodyCheckParityTest {
    @Test fun matchesTheReference() {
        val lines = javaClass.classLoader!!.getResourceAsStream("nudenet_parity.txt")!!.bufferedReader().readLines()
            .filter { !it.startsWith("#") }
        var compared = 0
        for (c in lines.indices step 3) {
            val anchors = lines[c].trim().toInt()
            val out = lines[c + 1].trim().split(' ').map { it.toFloat() }.toFloatArray()
            val want = lines.getOrElse(c + 2) { "" }.trim().split(' ').filter { it.isNotEmpty() }.map {
                BodyCheck.LABELS[it.substringBefore(':').toInt()] to it.substringAfter(':').toDouble()
            }
            val got = BodyCheck.detections(out, anchors).filter { it.score >= 0.25 }.map { it.label to it.score }
            assertEquals("case ${c / 3}: count", want.size, got.size)
            for ((w, g) in want.zip(got)) {
                assertEquals("case ${c / 3}", w.first, g.first)
                assertEquals("case ${c / 3}", w.second, g.second, 1e-4)
            }
            compared += want.size
        }
        assert(compared > 100) { "fixture too small: $compared" }
    }
}
