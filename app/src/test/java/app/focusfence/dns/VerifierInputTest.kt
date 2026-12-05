package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifierInputTest {
    @Test
    fun aTallScreenIsCroppedToItsMiddleSquare() =
        assertEquals(ImageRegions.Box(0, 660, 1080, 1740), VerifierInput.centerSquare(1080, 2400))

    @Test
    fun channelsRunFromMinusOneToOne() {
        assertEquals(-1f, VerifierInput.normalize(0), 1e-6f)
        assertEquals(1f, VerifierInput.normalize(255), 1e-6f)
    }

    @Test
    fun thresholdUsesBothLogits() {
        assertEquals(0.779, requireNotNull(VerifierInput.probability(0.813f, -0.446f)), 0.001)
        assertEquals(0.5, requireNotNull(VerifierInput.probability(3f, 3f)), 1e-6)
        assertEquals(null, VerifierInput.probability(Float.NaN, 0f))
    }

    @Test
    fun onlyTheBodyFindingsInputCanConfirmIt() {
        val incident = Incident()
        fun level(source: String, crop: Double?) = incident.level(
            "test.app", "body", null, 1, BodyCheck.Kind.NUDITY,
            VerifierInput.decidingScore(source, whole = 0.95, crop = crop),
        )
        assertEquals(Incident.Level.QUIET, level("r0", 0.2))
        assertEquals(Incident.Level.QUIET, level("s0", null))
        assertEquals(Incident.Level.ALERT, level("whole", 0.2))
    }

    @Test
    fun releaseOnlyScoresTheWholeScreenWhenItDecides() {
        assertTrue(VerifierInput.needsWholeScore("whole", debug = false))
        assertFalse(VerifierInput.needsWholeScore("r0", debug = false))
        assertFalse(VerifierInput.needsWholeScore("s0", debug = false))
        assertFalse(VerifierInput.needsWholeScore(null, debug = false))
        assertTrue(VerifierInput.needsWholeScore("r0", debug = true))
        assertEquals(0.42, VerifierInput.decidingScore("r0", whole = null, crop = 0.42))
        assertEquals(null, VerifierInput.decidingScore("r0", whole = null, crop = null))
    }

    private fun pattern(side: Int) = IntArray(side * side) {
        val x = it % side
        val y = it / side
        (0xFF shl 24) or (((x * 37 + y * 11) % 256) shl 16) or (((x * y * 7) % 256) shl 8) or ((x * 3 + y * 53) % 256)
    }

    /** [expected] is Pillow 13's bicubic resize of the same pattern; rounding may differ by one. */
    private fun assertAsPillow(side: Int, size: Int, expected: List<Int>) {
        val got = VerifierInput.resize(pattern(side), side, size)
        assertEquals(expected.size, got.size)
        expected.forEachIndexed { i, rgb ->
            for (shift in listOf(16, 8, 0)) assertEquals("pixel $i", ((rgb shr shift) and 0xFF).toDouble(), ((got[i] shr shift) and 0xFF).toDouble(), 1.0)
        }
    }

    @Test
    fun shrinkingMatchesThePublishedFilter() = assertAsPillow(12, 5, listOf(2360364, 8261683, 12066107, 3550018, 8470345, 4067485, 10109348, 11565740, 4827315, 10196922, 5840198, 12024397, 7978837, 5797468, 12091235, 7678881, 12691624, 4552112, 7905207, 13797054, 9781076, 10327899, 3833699, 10258026, 10509681))

    @Test
    fun enlargingMatchesToo() = assertAsPillow(5, 8, listOf(0, 786432, 2490368, 3997697, 5570563, 7077893, 8781831, 9830408, 196626, 1114387, 2818581, 4326423, 5899801, 7407387, 9111837, 10160670, 589880, 1638969, 3344187, 4853053, 6426943, 7935553, 9641027, 10690372, 983129, 2098266, 3804508, 5313630, 6888288, 8397666, 10103652, 11153509, 1441915, 2492028, 4198782, 5708672, 7284098, 8794244, 10500998, 11551367, 1900700, 2951069, 4658847, 6169249, 7745699, 9256357, 10963879, 12014760, 2425026, 3475907, 5184453, 6695879, 8273097, 9784267, 11492813, 12544206, 2752728, 3803865, 5513179, 7024861, 8602335, 10114017, 11823331, 12874980))
}
