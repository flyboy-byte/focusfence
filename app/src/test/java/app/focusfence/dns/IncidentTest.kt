package app.focusfence.dns

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncidentTest {
    private val scene = 0x0F0F0F0FL
    private val other = scene.inv()
    private val minute = 60_000L

    @Test
    fun theSameSceneIsToldOnce() {
        val i = Incident()
        assertFalse(i.continues("app", scene, 0))
        i.told("app", scene, 0)
        assertTrue(i.continues("app", scene xor 1L, 5 * minute))
        assertFalse(i.continues("app", other, 6 * minute))
        assertFalse(i.continues("another.app", scene, 6 * minute))
        assertFalse(i.continues("app", null, 6 * minute))
    }

    @Test
    fun aQuietSpellOrALongSceneIsNewsAgain() {
        val i = Incident()
        i.told("app", scene, 0)
        assertFalse(i.continues("app", scene, 11 * minute))
        i.told("app", scene, 0)
        for (t in 1..3) assertTrue(i.continues("app", scene, t * 9 * minute))
        assertFalse(i.continues("app", scene, 31 * minute))
    }

    @Test
    fun doubtfulRoutesAreUncertain() {
        for (why in listOf("repeat", "strong", "persistent", "corroborated")) assertTrue(Incident.uncertain(why))
        assertTrue(Incident.uncertain("context", BodyCheck.Kind.NONE))
        assertTrue(Incident.uncertain("context", null))
        assertFalse(Incident.uncertain("context", BodyCheck.Kind.NUDITY))
        assertFalse(Incident.uncertain("context", BodyCheck.Kind.SUGGESTIVE))
        assertFalse(Incident.uncertain("body", BodyCheck.Kind.NUDITY))
        assertFalse(Incident.uncertain(null))
    }
}
