package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertGroupTest {
    private val t0 = 1_800_000_000_000L
    private val minute = 60_000L

    private fun alert(comp: String, state: String, detail: String) =
        Digest.alertText(LogEvents.service(t0, comp, state, detail))!!

    private val shot = alert("partner", "shot_auto_sent", "suggestive 52%")
    private val words = alert("monitor", "text", "Chrome")
    private val off = alert("vpn", "stop", "user")

    @Test
    fun theKindsThatArriveInRunsAreRecognisedFromTheirOwnWording() {
        assertTrue(Digest.arrivesInRuns(shot))
        assertTrue(Digest.arrivesInRuns(words))
        assertTrue(Digest.arrivesInRuns(alert("block", "repeated", "cat=adult,n=3")))
        assertFalse(Digest.arrivesInRuns(off))
        assertFalse(Digest.arrivesInRuns(alert("admin", "admin_disabled", "")))
        assertFalse(Digest.arrivesInRuns(alert("partner", "shot_shared", "porn 90%")))
    }

    @Test
    fun aRunBuzzesOnceAnHourAndKeepsEveryLine() {
        val first = AlertGroup.post(emptyList(), listOf(shot), 0, t0)
        assertTrue(first.sound)
        val second = AlertGroup.post(first.lines, listOf(words), first.soundedAt, t0 + 5 * minute)
        assertFalse(second.sound)
        assertEquals(listOf(shot, words), second.lines.map { it.text })
        // The hour runs from the last sound, so a steady run still buzzes once an hour.
        val third = AlertGroup.post(second.lines, listOf(shot), second.soundedAt, t0 + 61 * minute)
        assertTrue(third.sound)
        assertEquals(listOf(words, shot), third.lines.map { it.text })
    }

    @Test
    fun anythingElseAlwaysBuzzesWithoutRestartingTheHour() {
        val first = AlertGroup.post(emptyList(), listOf(shot), 0, t0)
        val change = AlertGroup.post(first.lines, listOf(off), first.soundedAt, t0 + 10 * minute)
        assertTrue(change.sound)
        assertEquals(first.soundedAt, change.soundedAt)
        val mixed = AlertGroup.post(change.lines, listOf(shot, off), change.soundedAt, t0 + 20 * minute)
        assertTrue(mixed.sound)
        assertEquals(t0 + 20 * minute, mixed.soundedAt)
    }

    @Test
    fun linesSurviveBeingStored() {
        val lines = listOf(AlertGroup.Line(t0, "a\tb\nc"), AlertGroup.Line(t0 + 1, shot))
        assertEquals(listOf(AlertGroup.Line(t0, "a b c"), lines[1]), AlertGroup.decode(AlertGroup.encode(lines)))
        assertEquals(emptyList<AlertGroup.Line>(), AlertGroup.decode(null))
    }
}
