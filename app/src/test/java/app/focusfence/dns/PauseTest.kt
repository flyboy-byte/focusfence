package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseTest {
    private fun d(blocks: Boolean, reason: String?, vararg cats: String) = Categories.Decision(blocks, reason, null, cats.toList())

    @Test fun aPauseRunsTenMinutesOnTheBootClockAndNoLonger() {
        val until = 1_000_000L + Pause.DURATION_MS
        assertTrue(Pause.running(until, 7, 1_000_001, 7))
        assertTrue(Pause.running(until, 7, until - 1, 7))
        assertFalse(Pause.running(until, 7, until, 7))
        // A restart starts the clock again, so a pause from before it must not count even if the numbers line up.
        assertFalse(Pause.running(until, 7, 1_000_001, 8))
        assertFalse(Pause.running(0, 7, 5, 7))
        assertEquals(Pause.DURATION_MS, Pause.remainingMs(until, 1_000_000))
        assertEquals(0, Pause.remainingMs(until, until + 5))
    }

    @Test fun twoPausesStartAtOnceInAnyTwentyFourHours() {
        val h = 3_600_000L
        val now = 100 * h
        assertEquals(2, Pause.freeLeft(emptyList(), now))
        assertEquals(1, Pause.freeLeft(listOf(now - h), now))
        assertEquals(0, Pause.freeLeft(listOf(now - 23 * h, now - h), now))
        // Not a calendar day: both fall out 24 hours after they started.
        assertEquals(1, Pause.freeLeft(listOf(now - 25 * h, now - h), now))
        assertEquals(2, Pause.freeLeft(listOf(now - 30 * h, now - 25 * h), now))
        // A clock set back doesn't hand out more: a start in the future counts as recent? No: it is ignored, not trusted.
        assertEquals(2, Pause.freeLeft(listOf(now + h), now))
    }

    @Test fun everythingOpensExceptTheBrowserGuards() {
        val rule = d(true, LogEvents.REASON_RULE)
        val list = d(true, LogEvents.REASON_CATEGORY, "adult")
        val guard = d(true, LogEvents.REASON_GUARD)
        assertTrue(Pause.opens(rule, true))
        assertTrue(Pause.opens(list, true))
        assertFalse(Pause.opens(guard, true))
        assertFalse(Pause.opens(rule, false))
        assertFalse(Pause.opens(d(false, LogEvents.REASON_ALLOW), true))
        // What it would have been stays in the record.
        val shown = Pause.effective(list)
        assertFalse(shown.blocks)
        assertEquals(LogEvents.REASON_CATEGORY, shown.reason)
        assertEquals(listOf("adult"), shown.categories)
    }

    @Test fun theLinesPartnersReadNameACategoryNeverASite() {
        assertEquals("Opened an adult site while blocking was paused", Pause.openedLine("adult", "opened"))
        assertEquals("Looked up a gambling site while blocking was paused", Pause.openedLine("gambling", "looked_up"))
        assertEquals("Paused blocking for 10 min, nothing flagged", Pause.endedLine(10, 0))
        assertEquals("Paused blocking for 4 min, 2 flagged", Pause.endedLine(4, 2))
        assertEquals("Paused blocking for 10 min, 1 risky-site lookup not seen on screen", Pause.endedLine(10, 0, 1))
        assertEquals("Paused blocking for 10 min, 3 risky-site lookups not seen on screen", Pause.endedLine(10, 0, 3))
        assertEquals("Paused blocking for 4 min, 2 flagged", Pause.endedLine(4, 2, 5))
    }

    @Test fun onlyARiskySiteIsAnAlertAndAPauseItselfIsOnlyAReportLine() {
        fun svc(state: String, detail: String? = null) = LogEvents.service(1, "pause", state, detail)
        assertEquals("Opened an adult site while blocking was paused", Digest.urgentText(svc("opened", "cat=adult")))
        assertEquals("Looked up an adult site while blocking was paused", Digest.urgentText(svc("looked_up", "cat=adult")))
        assertNull(Digest.urgentText(svc("started", "min=10")))
        assertNull(Digest.urgentText(svc("ended", "min=10,flagged=0,early=false")))
        // But the report keeps it, so a pause is never a silent gap.
        assertEquals("Paused blocking for 10 min, nothing flagged", Digest.alertText(svc("ended", "min=10,flagged=0,early=false")))
        assertEquals(AlertKind.INFO, AlertKind.of("Paused blocking for 10 min, nothing flagged"))
        assertEquals("Paused blocking for 10 min, 2 risky-site lookups not seen on screen", Digest.alertText(svc("ended", "min=10,flagged=0,early=false,unconfirmed=2")))
        assertEquals(AlertKind.LOOK, AlertKind.of("Opened an adult site while blocking was paused"))
    }

    @Test fun aPausedHomeNeverSaysProtected() {
        assertEquals(HomeStatus.Overall.PAUSED, HomeStatus.overall(true, false, HomeStatus.Checks.ON, paused = true))
        assertEquals(HomeStatus.Overall.PROTECTED, HomeStatus.overall(true, false, HomeStatus.Checks.ON))
        // A failing filter or an off one outranks a pause.
        assertEquals(HomeStatus.Overall.FILTER_PROBLEM, HomeStatus.overall(true, true, HomeStatus.Checks.ON, paused = true))
        assertEquals(HomeStatus.Overall.OFF, HomeStatus.overall(false, false, HomeStatus.Checks.ON, paused = true))
    }

    @Test fun theLogRecordSaysWhatItWouldHaveBeen() {
        val r = LogEvents.dns(1, "example.com", 1, LogEvents.DECISION_ALLOWED, LogEvents.REASON_CATEGORY, null, listOf("adult"), paused = true)
        assertEquals(true, r["paused"])
        assertEquals(LogEvents.DECISION_ALLOWED, r["decision"])
        assertFalse(LogEvents.dns(1, "example.com", 1, LogEvents.DECISION_ALLOWED).containsKey("paused"))
    }
}
