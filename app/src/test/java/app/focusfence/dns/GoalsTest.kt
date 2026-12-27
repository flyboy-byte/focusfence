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

    @Test fun aWeekOfDaysCanBeSetAndNoFurther() {
        val g = Goal("a", "Walk", 7, mon - 30)
        assertTrue(Goals.canSet(thu, thu))
        assertTrue("six days back is the last", Goals.canSet(thu - 6, thu))
        assertFalse(Goals.canSet(thu - 7, thu))
        assertFalse("the future", Goals.canSet(thu + 1, thu))
        val fresh = Goal("b", "Read", 7, thu)
        val back = Goals.cycle(fresh, thu - 3, thu)
        assertEquals("a goal made today can be filled in for days just gone", setOf(thu - 3), back.done)
        assertEquals("and begins on the earliest day marked", thu - 3, back.createdDay)
        assertEquals("clearing a day doesn't move it back", thu, Goals.cycle(Goals.cycle(Goals.cycle(fresh, thu, thu), thu, thu), thu, thu).createdDay)
        assertEquals(g, Goals.cycle(g, thu - 7, thu))
        assertEquals(g, Goals.cycle(g, thu + 1, thu))
    }

    @Test fun aTapCyclesBlankGreenRedBlank() {
        val g = Goal("a", "Walk", 7, mon - 30)
        val green = Goals.cycle(g, thu - 2, thu)
        assertEquals(Goals.Mark.DONE, Goals.mark(green, thu - 2, thu))
        val red = Goals.cycle(green, thu - 2, thu)
        assertEquals(Goals.Mark.MISSED, Goals.mark(red, thu - 2, thu))
        assertTrue("never both", thu - 2 !in red.done)
        assertEquals(g, Goals.cycle(red, thu - 2, thu))
        assertEquals("home's tap: green, then blank", setOf(thu), Goals.toggle(g, thu, thu).done)
        assertEquals(emptySet<Long>(), Goals.toggle(Goals.toggle(g, thu, thu), thu, thu).done)
        assertEquals("a red day becomes green", Goals.Mark.DONE, Goals.mark(Goals.toggle(red, thu - 2, thu), thu - 2, thu))
    }

    @Test fun dailyStreakCountsBackAndAnOpenTodayDoesNotBreakIt() {
        val g = Goal("a", "Walk", 7, mon - 30, setOf(thu - 1, thu - 2, thu - 3, thu - 5))
        assertEquals("four days back is red by now", 3, Goals.streak(g, thu))
        assertEquals(4, Goals.streak(g.copy(done = g.done + thu), thu))
        assertEquals("days before the goal don't count", 2, Goals.streak(g.copy(createdDay = thu - 2), thu))
    }

    @Test fun aRecentBlankDayIsSkippedAndAnOlderOneBreaks() {
        val g = Goal("a", "Walk", 7, mon - 60, setOf(thu, thu - 2, thu - 3))
        assertEquals("yesterday is blank but can still be filled in", 3, Goals.streak(g, thu))
        assertEquals("blank today and yesterday, a run before", 3, Goals.streak(g.copy(done = setOf(thu - 4, thu - 3, thu - 2)), thu))
        assertEquals("thu-3 turned red", 2, Goals.streak(g.copy(done = setOf(thu, thu - 1, thu - 4)), thu))
    }

    @Test fun aRedDayBreaksTheRun() {
        val g = Goal("a", "Walk", 7, mon - 60, setOf(thu, thu - 2, thu - 3), missed = setOf(thu - 1))
        assertEquals(1, Goals.streak(g, thu))
        assertEquals("today red: nothing in a row", 0, Goals.streak(g.copy(missed = setOf(thu), done = setOf(thu - 1)), thu))
    }

    @Test fun aWeeklyGoalSkipsAShortWeekStillInsideTheWindowOnly() {
        val twoAgo = setOf(mon - 14, mon - 13, mon - 12)
        val g = Goal("a", "Gym", 3, mon - 90, twoAgo + setOf(mon - 7))
        // Monday: last week (3 ticks needed, 1 made) ended yesterday, inside the window: skipped, not a break.
        assertEquals("last week is short but can still be filled in", 1, Goals.streak(g, mon))
        // Seven days on, last week ended 8 days ago: it is short and too old to fix, so the run ends there.
        assertEquals("short and too old to fix", 0, Goals.streak(g, mon + 7))
        assertEquals("filled in, it counts", 2, Goals.streak(g.copy(done = g.done + setOf(mon - 6, mon - 5)), mon))
    }

    @Test fun milestonesAndRunStartSurviveASkippedBlank() {
        val g = Goal("a", "Walk", 7, mon - 60, done = setOf(thu, thu - 2, thu - 3, thu - 4, thu - 5, thu - 6))
        assertEquals(thu - 6, Goals.runStart(g, thu))
        assertEquals(6, Goals.streak(g, thu))
        assertEquals(7, Goals.milestone(g, 6, 7, 0))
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
        val g = Goal("id1", "Walk", 4, mon, setOf(mon, mon - 1), setOf(mon - 3))
        assertEquals(g, Goals.decode(Goals.encode(g)))
        assertEquals("a goal saved by an older app has no red days", g.copy(missed = emptySet()),
            Goals.decode(Goals.encode(g.copy(missed = emptySet())).substringBeforeLast('\u001F')))
        assertNull(Goals.decode("nonsense"))
        assertEquals(7, Goals.decode(Goals.encode(g.copy(perWeek = 12)))!!.perWeek)
    }

    @Test fun reportLinesCarryFourWeeksOfTicks() {
        val g = Goal("id1", "Walk", 7, mon - 60, setOf(thu, thu - 1, thu - 40))
        val auto = (thu - 27..thu - 3).joinToString(",")
        assertEquals("unmarked days go out as red", "Walk\t7\t2\t2\t${mon - 60}\t${thu - 1},$thu\tid1\t$auto", Goals.reportLines(listOf(g), thu))
        val red = g.copy(createdDay = thu - 3, done = setOf(thu - 1, thu), missed = setOf(thu - 3, thu - 2, thu - 40))
        assertEquals("Walk\t7\t2\t2\t${thu - 3}\t${thu - 1},$thu\tid1\t${thu - 3},${thu - 2}", Goals.reportLines(listOf(red), thu))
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
        assertEquals("a blank in the window is the same run", thu - 6, Goals.runStart(g.copy(done = g.done - (thu - 1)), thu))
        assertEquals("after a red day, a new run", thu, Goals.runStart(g.copy(done = g.done - (thu - 1), missed = setOf(thu - 1)), thu))
        assertNull(Goals.runStart(g.copy(done = emptySet()), thu))
    }

    @Test fun todaysCountLeavesOutAWeeklyGoalAlreadyMet() {
        val thu = 20_000L
        val daily = Goal("a", "Walk", 7, thu - 10, done = setOf(thu))
        val metThisWeek = Goal("b", "Gym", 1, thu - 10, done = setOf(thu - 1))
        val (done, due) = Goals.today(listOf(daily, metThisWeek), thu)
        assertEquals(1, done)
        assertEquals(if (Goals.weekMet(metThisWeek, thu)) 1 else 2, due)
    }

    /** What a partner's phone reads back is what the owner's phone wrote (plan 29 A). */
    @Test fun partnersReadGoalsBack() {
        val g = Goals.Goal("g1", "Off my phone by 11", 5, 100, setOf(108, 109), emptySet())
        val back = Goals.parseReport(Goals.reportLines(listOf(g), 110)).single()
        assertEquals(Goals.Shared("Off my phone by 11", 5, Goals.streak(g, 110), Goals.weekCount(g, 110), "g1"), back)
        assertEquals(emptyList<Goals.Shared>(), Goals.parseReport(null))
        assertEquals(emptyList<Goals.Shared>(), Goals.parseReport("broken line"))
    }

    @Test fun anUnmarkedDayOfADailyGoalTurnsRedAfterTwoDays() {
        val g = Goal("a", "Walk", 7, thu - 10)
        assertEquals(Goals.Mark.BLANK, Goals.mark(g, thu, thu))
        assertEquals(Goals.Mark.BLANK, Goals.mark(g, thu - 2, thu))
        assertEquals(Goals.Mark.MISSED, Goals.mark(g, thu - 3, thu))
        assertEquals("before the goal", Goals.Mark.BLANK, Goals.mark(g, thu - 11, thu))
        assertEquals("rest days of a weekly goal", Goals.Mark.BLANK, Goals.mark(g.copy(perWeek = 3), thu - 3, thu))
        assertEquals("one tap makes it green", Goals.Mark.DONE, Goals.mark(Goals.cycle(g, thu - 3, thu), thu - 3, thu))
        assertTrue("partners see it red", Goals.reportLines(listOf(g), thu).split('\t')[7].split(',').contains("${thu - 3}"))
    }
}
