package app.focusfence.dns

import app.focusfence.dns.SyncSteps.Outcome
import app.focusfence.dns.SyncSteps.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStepsTest {
    private val partner = SyncSteps.partnerName("abc")

    @Test
    fun aFailingPartnerReportDoesNotHideBehindAGoodOwnerSync() {
        val steps = listOf(Step("heartbeat", Outcome.OK), Step(partner, Outcome.FAILED, "feed HTTP 500", 5))
        assertTrue(SyncSteps.ownerOk(steps))
        assertEquals(setOf("abc"), SyncSteps.failedPartners(steps).keys)
        assertFalse(SyncSteps.ownerOk(listOf(Step("heartbeat", Outcome.FAILED))))
    }

    @Test
    fun waitingForAKeyIsNotAFailure() =
        assertTrue(SyncSteps.failedPartners(listOf(Step(partner, Outcome.WAITING))).isEmpty())

    @Test
    fun aStepThatKeepsFailingKeepsItsStartTime() {
        val first = listOf(Step(partner, Outcome.FAILED, "offline", 100))
        assertEquals(100L, SyncSteps.carry(first, listOf(Step(partner, Outcome.FAILED, "offline", 900))).single().atMs)
        assertEquals(900L, SyncSteps.carry(emptyList(), listOf(Step(partner, Outcome.FAILED, "", 900))).single().atMs)
    }

    @Test
    fun theStoredFormRoundTripsAndGarbageIsDropped() {
        val steps = listOf(Step("alerts", Outcome.OK, "", 3), Step(partner, Outcome.FAILED, "a\tb", 4))
        assertEquals(listOf(steps[0], steps[1].copy(detail = "a b")), SyncSteps.decode(SyncSteps.encode(steps)))
        assertTrue(SyncSteps.decode("nonsense\nx\tMAYBE\t1\t").isEmpty())
        assertTrue(SyncSteps.decode(null).isEmpty())
    }
}
