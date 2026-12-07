package app.focusfence.dns

import app.focusfence.dns.Goals.Goal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalsTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()
    private val mon = day(2026, 12, 7)
    private val thu = mon + 3

    @Test fun weeksStartOnMonday() {
        assertEquals(mon, Goals.weekStart(mon))
        assertEquals(mon, Goals.weekStart(mon + 6))
        assertEquals(mon - 7, Goals.weekStart(mon - 1))
    }

    @Test fun onlyTodayAndYesterdayCanBeTicked() {
        val g = Goal("a", "Walk", 7, mon - 30)
        assertEquals(setOf(thu), Goals.toggle(g, thu, thu).done)
        assertEquals(setOf(thu - 1), Goals.toggle(g, thu - 1, thu).done)
        assertEquals(g, Goals.toggle(g, thu - 2, thu))
        assertEquals(g, Goals.toggle(g, thu + 1, thu))
        assertEquals("a second tap unticks", emptySet<Long>(), Goals.toggle(Goals.toggle(g, thu, thu), thu, thu).done)
    }

    @Test fun dailyStreakCountsBackAndAnOpenTodayDoesNotBreakIt() {
        val g = Goal("a", "Walk", 7, mon - 30, setOf(thu - 1, thu - 2, thu - 3, thu - 5))
        assertEquals(3, Goals.streak(g, thu))
        assertEquals(4, Goals.streak(g.copy(done = g.done + thu), thu))
        assertEquals("yesterday missed", 0, Goals.streak(g, thu + 1))
        assertEquals("days before the goal don't count", 2, Goals.streak(g.copy(createdDay = thu - 2), thu))
    }

    @Test fun weeklyGoalCountsWeeksWithTheTargetMet() {
        val lastWeek = setOf(mon - 7, mon - 5, mon - 3)
        val twoAgo = setOf(mon - 14, mon - 13, mon - 12)
        val g = Goal("a", "Gym", 3, mon - 60, lastWeek + twoAgo + setOf(mon, mon + 1))
        assertEquals(2, Goals.weekCount(g, thu))
        assertFalse(Goals.weekMet(g, thu))
        assertEquals("this week is still open", 2, Goals.streak(g, thu))
        assertEquals(3, Goals.streak(g.copy(done = g.done + thu), thu))
        assertEquals("two weeks ago fell short", 1, Goals.streak(g.copy(done = g.done - (mon - 12)), thu))
    }

    @Test fun changesThatLoosenGoOutAtOnceWithoutTheText() {
        val g = Goal("a", "No phone in bed", 7, mon)
        assertEquals(Goals.ADDED, Goals.change(null, g))
        assertEquals(Goals.REMOVED, Goals.change(g, null))
        assertEquals(Goals.EASED, Goals.change(g, g.copy(perWeek = 5)))
        assertEquals(Goals.RAISED, Goals.change(g.copy(perWeek = 5), g))
        assertEquals(Goals.REWORDED, Goals.change(g, g.copy(title = "Less phone in bed")))
        assertNull(Goals.change(g, g.copy(done = setOf(mon))))
        assertTrue(Goals.isUrgent(Goals.EASED)); assertTrue(Goals.isUrgent(Goals.REMOVED)); assertTrue(Goals.isUrgent(Goals.REWORDED))
        assertFalse(Goals.isUrgent(Goals.ADDED)); assertFalse(Goals.isUrgent(Goals.RAISED))
        assertEquals("A goal was made easier (every day → 5 days a week)", Goals.alertText(Goals.EASED, Goals.perWeekDetail(7, 5)))
    }

    @Test fun titlesAreOneSafeLine() {
        assertEquals("Read a book", Goals.cleanTitle("  Read\ta\nbook \u001F "))
        assertEquals(Goals.MAX_TITLE, Goals.cleanTitle("x".repeat(200)).length)
    }

    @Test fun storageRoundTripsAndRejectsJunk() {
        val g = Goal("id1", "Walk", 4, mon, setOf(mon, mon - 1))
        assertEquals(g, Goals.decode(Goals.encode(g)))
        assertNull(Goals.decode("nonsense"))
        assertEquals(7, Goals.decode(Goals.encode(g.copy(perWeek = 12)))!!.perWeek)
    }

    @Test fun reportLinesCarryFourWeeksOfTicks() {
        val g = Goal("id1", "Walk", 7, mon - 60, setOf(thu, thu - 1, thu - 40))
        assertEquals("Walk\t7\t2\t2\t${mon - 60}\t${thu - 1},$thu\tid1", Goals.reportLines(listOf(g), thu))
    }

    @Test fun streakMilestonesAreToldOncePerRun() {
        val g = Goal("a", "Walk", 7, mon - 60)
        assertEquals(7, Goals.milestone(g, 6, 7, 0))
        assertNull(Goals.milestone(g, 7, 8, 7))
        assertNull("already told", Goals.milestone(g, 6, 7, 7))
        assertNull("unticking", Goals.milestone(g, 7, 6, 0))
        assertEquals(4, Goals.milestone(g.copy(perWeek = 3), 3, 4, 0))
        assertEquals("A goal reached 7 days in a row", Goals.alertText(Goals.STREAK, Goals.streakDetail(7, true)))
        assertEquals("A goal reached 4 weeks in a row", Goals.alertText(Goals.STREAK, Goals.streakDetail(4, false)))
        assertTrue(Goals.isUrgent(Goals.STREAK))
    }

    @Test fun aRunKeepsItsStartWhenTodayIsUnticked() {
        val g = Goal("a", "Walk", 7, mon - 60, done = (thu - 6..thu).toSet())
        assertEquals(thu - 6, Goals.runStart(g, thu))
        assertEquals("today still open: same run", thu - 6, Goals.runStart(g.copy(done = g.done - thu), thu))
        assertEquals("after a break, a new run", thu, Goals.runStart(g.copy(done = g.done - (thu - 1)), thu))
        assertNull(Goals.runStart(g.copy(done = emptySet()), thu))
    }
}
