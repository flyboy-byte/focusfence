package app.focusfence.dns

import app.focusfence.dns.BlockingSummary.Left
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockingSummaryTest {
    private fun entry(site: String, last: Long, count: Int = 1) = BlockHistory.Entry(site, last, last, count, "rule")

    @Test fun glanceNeverGoesNegative() {
        assertEquals(BlockingSummary.Glance(0, 12, 2), BlockingSummary.glance(-1, 12, 2))
    }

    @Test fun timeLeftListsBudgetsFirstThenWindowsThenCommitments() {
        val rules = listOf(
            BlockRule("always.example"),
            BlockRule("paths.example", allowPaths = listOf("/a")),
            BlockRule("window.example", startMinute = 18 * 60, endMinute = 21 * 60),
            BlockRule("budget.example", budgetMinutes = 30),
            BlockRule("later.example", commitUntilEpochMillis = 5_000L),
            BlockRule("done.example", commitUntilEpochMillis = 500L),
        )
        val left = BlockingSummary.timeLeft(rules, { if (it == "budget.example") 12 else 0 }, nowMinute = 19 * 60, nowMs = 1_000L)
        assertEquals(listOf("budget.example", "window.example", "later.example"), left.map { it.domain })
        val budget = left[0] as Left.Budget
        assertEquals(18, budget.remaining)
        assertEquals(false, budget.exhausted)
        val window = left[1] as Left.Window
        assertTrue("19:00 is inside 18:00-21:00", window.blockedNow)
        assertEquals("it opens at 21:00", 21 * 60, window.changeAtMinute)
    }

    @Test fun aWindowSaysWhenItNextCloses() {
        val rules = listOf(BlockRule("w.example", startMinute = 22 * 60, endMinute = 6 * 60))
        val noon = BlockingSummary.timeLeft(rules, { 0 }, 12 * 60, 0).single() as Left.Window
        assertEquals(false, noon.blockedNow); assertEquals("blocks from 22:00", 22 * 60, noon.changeAtMinute)
        val night = BlockingSummary.timeLeft(rules, { 0 }, 23 * 60, 0).single() as Left.Window
        assertEquals(true, night.blockedNow); assertEquals("blocked until 06:00, across midnight", 6 * 60, night.changeAtMinute)
    }

    @Test fun anUsedUpBudgetStillShows() {
        val b = BlockingSummary.timeLeft(listOf(BlockRule("b.example", budgetMinutes = 10)), { 25 }, 0, 0).single() as Left.Budget
        assertEquals(true, b.exhausted); assertEquals(0, b.remaining)
    }

    @Test fun blockedTodayCountsVisitsAndRanksTheTopSites() {
        val day = 1_000_000L; val end = day + 86_400_000L
        val entries = listOf(
            entry("a.example", day + 10), entry("a.example", day + 20), entry("b.example", day + 30, count = 9),
            entry("c.example", day + 40), entry("old.example", day - 5), entry("later.example", end),
        )
        val t = BlockingSummary.blockedToday(entries, day, end)
        assertEquals(4, t.count)
        assertEquals(listOf("a.example" to 2, "b.example" to 1, "c.example" to 1), t.top)
        assertEquals("ties by lookups, so b (9) before c (1)", "b.example", t.top[1].first)
        assertEquals(1, BlockingSummary.blockedToday(entries, day, end, top = 1).top.size)
        assertEquals(BlockingSummary.BlockedToday(0, emptyList()), BlockingSummary.blockedToday(emptyList(), day, end))
    }

    @Test fun topAppsSkipsOursAndTheLauncherAndTinyTimes() {
        val usage = listOf("a" to 5L * 60_000, "home" to 90L * 60_000, "b" to 30_000L, "us" to 60L * 60_000, "c" to 20L * 60_000)
        assertEquals(listOf("c", "a"), BlockingSummary.topApps(usage, skip = setOf("home", "us")).map { it.first })
        assertEquals(1, BlockingSummary.topApps(usage, skip = emptySet(), n = 1).size)
    }
}
