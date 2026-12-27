package app.focusfence.dns

/**
 * The owner's own goals (plan 23): a line of their text and how many days a week, ticked by hand. Partners see each
 * goal's progress in the sealed report. Pure: days are local epoch days (LocalDate.toEpochDay), supplied by the caller.
 *
 * The text is the owner's words, so it leaves the phone only inside the sealed report ([reportLines]); alerts about a
 * goal never carry it ([LogEvents.service] with comp "goal" and no detail text), because alert text is server-readable.
 */
object Goals {
    const val MAX_GOALS = 12
    const val MAX_TITLE = 80
    /** Ticks older than this are dropped from storage: enough for any streak a partner looks at and the report's weeks. */
    const val KEEP_DAYS = 400
    /** Days of ticks each report carries: four weeks, enough for the report's week and a little history. */
    const val REPORT_DAYS = 28

    data class Goal(
        val id: String,
        val title: String,
        /** 1..7; 7 is "every day". */
        val perWeek: Int,
        /** The local day it was set: days before it neither count nor break a streak. */
        val createdDay: Long,
        val done: Set<Long> = emptySet(),
        /** Days marked missed (red). A day is never in both [done] and [missed]; a day in neither is blank. */
        val missed: Set<Long> = emptySet(),
    ) {
        val daily get() = perWeek >= 7
    }

    /** What the owner typed, made safe to store and show: one line, no control characters, at most [MAX_TITLE]. */
    fun cleanTitle(s: String): String =
        s.replace(Regex("[\\p{Cntrl}\\u2028\\u2029]+"), " ").replace(Regex("\\s+"), " ").trim().take(MAX_TITLE).trim()

    fun clampPerWeek(n: Int) = n.coerceIn(1, 7)

    /** Days back the owner can still set, today included: a week, so a forgotten evening or two can be caught up. */
    const val EDIT_DAYS = 7

    /**
     * A day can be set (green, red or blank) when it is today or one of the 6 before. A day before the goal was made is
     * fine: marking it moves the goal's first day back to it ([set]), so a goal made today can still be filled in for the
     * days just gone.
     */
    fun canSet(day: Long, today: Long) = day in (today - (EDIT_DAYS - 1))..today

    fun canSet(g: Goal, day: Long, today: Long) = canSet(day, today)

    /** The three states of one day. */
    enum class Mark { BLANK, DONE, MISSED }

    /** How long a day of a daily goal can sit unmarked before it counts as missed: today and the two days before. */
    const val BLANK_DAYS = 3

    /**
     * A daily goal's day left unmarked turns red after [BLANK_DAYS]; it can still be marked green while [canSet]. A goal
     * for some days a week has rest days, so its blank days stay blank.
     */
    fun mark(g: Goal, day: Long, today: Long): Mark = when {
        day in g.done -> Mark.DONE
        day in g.missed -> Mark.MISSED
        g.daily && day >= g.createdDay && day <= today - BLANK_DAYS -> Mark.MISSED
        else -> Mark.BLANK
    }

    private fun set(g: Goal, day: Long, to: Mark, today: Long): Goal {
        val keep = today - KEEP_DAYS
        val done = (g.done - day).filter { it > keep }.toSet()
        val missed = (g.missed - day).filter { it > keep }.toSet()
        return when (to) {
            Mark.DONE -> g.copy(done = done + day, missed = missed, createdDay = minOf(g.createdDay, day))
            Mark.MISSED -> g.copy(done = done, missed = missed + day, createdDay = minOf(g.createdDay, day))
            Mark.BLANK -> g.copy(done = done, missed = missed)
        }
    }

    /** A tap on a day: blank → green → red → blank (an old daily day: red ↔ green). Days outside [canSet] don't change. */
    fun cycle(g: Goal, day: Long, today: Long): Goal {
        if (!canSet(g, day, today)) return g
        val next = when (mark(g, day, today)) {
            Mark.BLANK -> Mark.DONE
            Mark.DONE -> Mark.MISSED
            // Blank would show red again, so an old red day goes straight to green.
            Mark.MISSED -> if (g.daily && day <= today - BLANK_DAYS) Mark.DONE else Mark.BLANK
        }
        return set(g, day, next, today)
    }

    /** Home's one-tap card: green or back to blank (a red day becomes green). */
    fun toggle(g: Goal, day: Long, today: Long): Goal {
        if (!canSet(g, day, today)) return g
        return set(g, day, if (day in g.done) Mark.BLANK else Mark.DONE, today)
    }

    /** Monday of the week [day] is in (epoch day 0, 1970-01-01, was a Thursday). */
    fun weekStart(day: Long): Long = day - Math.floorMod(day + 3, 7L)

    /** Days ticked this week, Monday to [today]. */
    fun weekCount(g: Goal, today: Long): Int {
        val ws = weekStart(today)
        return g.done.count { it in ws..today }
    }

    /**
     * Today's count, done to due. A goal not done every day is due today only until the week's target is met, unless it
     * was done today.
     */
    fun today(goals: List<Goal>, today: Long): Pair<Int, Int> {
        val due = goals.filter { it.daily || !weekMet(it, today) || today in it.done }
        return due.count { today in it.done } to due.size
    }

    fun weekMet(g: Goal, today: Long) = weekCount(g, today) >= g.perWeek

    /**
     * The units a run is made of, newest first: green days for a daily goal, weeks (their Monday) with the target met for
     * the others. A day still blank ([mark]) neither counts nor breaks; a red day ends a daily run, and a week short of
     * its target ends a weekly one once it is older than the edit window ([EDIT_DAYS]). Today, or this week, counts once it's
     * done and doesn't break the run while it's open. Nothing before the goal's first day counts.
     */
    private fun run(g: Goal, today: Long): List<Long> {
        val out = ArrayList<Long>()
        val windowStart = today - (EDIT_DAYS - 1)
        if (g.daily) {
            var d = today
            while (d >= g.createdDay && d > today - KEEP_DAYS) {
                when {
                    d in g.done -> out += d
                    mark(g, d, today) == Mark.MISSED -> break
                }
                d--
            }
        } else {
            var ws = weekStart(today)
            if (weekMet(g, today)) out += ws
            ws -= 7
            while (ws + 6 >= g.createdDay && ws > today - KEEP_DAYS) {
                if (g.done.count { it in ws..ws + 6 } >= g.perWeek) out += ws
                else if (ws + 6 < windowStart) break // short of the target, and too old to be filled in
                ws -= 7
            }
        }
        return out
    }

    /** Days in a row ticked for a daily goal; weeks in a row with the target met for the others. See [run]. */
    fun streak(g: Goal, today: Long): Int = run(g, today).size

    /** Streaks worth telling partners about: days for a daily goal, weeks for the others. */
    val DAY_MILESTONES = listOf(7, 14, 30, 60, 100, 180, 365)
    val WEEK_MILESTONES = listOf(4, 8, 12, 26, 52)

    /**
     * The milestone a tick just reached, or null: the streak went from [before] to [after] and crossed one that hasn't
     * been announced for this goal yet ([announced], the highest so far; it resets when the streak breaks).
     */
    fun milestone(g: Goal, before: Int, after: Int, announced: Int): Int? {
        if (after <= before) return null
        val m = (if (g.daily) DAY_MILESTONES else WEEK_MILESTONES).lastOrNull { it in (before + 1)..after } ?: return null
        return m.takeIf { it > announced }
    }

    /**
     * The first day of the current run (its first Monday for a weekly goal), so a milestone is told once per run:
     * unticking and ticking today again is the same run, a run after a break is a new one. Null with no streak.
     * [run] lists newest first, so the last entry is the oldest.
     */
    fun runStart(g: Goal, today: Long): Long? = run(g, today).lastOrNull()

    fun streakDetail(n: Int, daily: Boolean) = "n=$n,unit=${if (daily) "day" else "week"}"

    /** What a change from [old] to [new] tells partners: "removed", "eased", "reworded" or null for none. */
    fun change(old: Goal?, new: Goal?): String? = when {
        old == null -> if (new != null) ADDED else null
        new == null -> REMOVED
        new.perWeek < old.perWeek -> EASED
        cleanTitle(new.title) != cleanTitle(old.title) -> REWORDED
        new.perWeek > old.perWeek -> RAISED
        else -> null
    }

    const val ADDED = "added"
    const val REMOVED = "removed"
    const val EASED = "eased"
    const val RAISED = "raised"
    const val REWORDED = "reworded"
    /** A streak milestone ([milestone]): good news, sent at once so partners can cheer. */
    const val STREAK = "streak"

    /** Partner-facing words for a goal record (no goal text: see the class comment). */
    fun alertText(state: String, detail: String?): String? = when (state) {
        ADDED -> "A new goal was set"
        REMOVED -> "A goal was removed"
        EASED -> "A goal was made easier" + (detail?.let { d -> perWeekChange(d)?.let { " ($it)" } } ?: "")
        RAISED -> "A goal was made harder" + (detail?.let { d -> perWeekChange(d)?.let { " ($it)" } } ?: "")
        REWORDED -> "A goal was reworded"
        STREAK -> detail?.let { d ->
            val n = d.substringAfter("n=", "").substringBefore(',').toIntOrNull() ?: return@let null
            val week = d.substringAfter("unit=", "").substringBefore(',') == "week"
            "A goal reached $n ${if (week) (if (n == 1) "week" else "weeks") else (if (n == 1) "day" else "days")} in a row"
        } ?: "A goal streak was reached"
        else -> null
    }

    /** Only easing, removing and rewording go out at once; a new or harder goal waits for the report. */
    fun isUrgent(state: String) = state == REMOVED || state == EASED || state == REWORDED || state == STREAK

    fun perWeekDetail(from: Int, to: Int) = "from=$from,to=$to"

    private fun perWeekChange(detail: String): String? {
        val from = detail.substringAfter("from=", "").substringBefore(',').toIntOrNull() ?: return null
        val to = detail.substringAfter("to=", "").substringBefore(',').toIntOrNull() ?: return null
        return "${often(from)} → ${often(to)}"
    }

    fun often(perWeek: Int) = if (perWeek >= 7) "every day" else "$perWeek days a week"

    /**
     * The report's `goals` field: one line per goal, "title\tperWeek\tstreak\tweekCount\tcreatedDay\tday,day,…\tid\tmissed,missed,…" with
     * the last [REPORT_DAYS] of ticks and of red days (the 8th field: older report pages ignore it); the id lets a
     * partner cheer that goal ([Replies]). Titles are [cleanTitle]d, so
     * they hold no tab or newline.
     */
    fun reportLines(goals: List<Goal>, today: Long): String = goals.joinToString("\n") { g ->
        listOf(
            cleanTitle(g.title), g.perWeek, streak(g, today), weekCount(g, today), g.createdDay,
            g.done.filter { it > today - REPORT_DAYS && it <= today }.sorted().joinToString(","), g.id,
            (today - REPORT_DAYS + 1..today).filter { mark(g, it, today) == Mark.MISSED }.joinToString(","),
        ).joinToString("\t")
    }

    /** One goal as a partner's phone reads it back from [reportLines]. [id] is null from apps before replies. */
    data class Shared(val title: String, val perWeek: Int, val streak: Int, val week: Int, val id: String?)

    private val SHARED_ID = Regex("^[A-Za-z0-9-]{1,16}$")

    fun parseReport(s: String?): List<Shared> = s.orEmpty().lineSequence().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size < 6 || p[0].isBlank()) return@mapNotNull null
        Shared(p[0], (p[1].toIntOrNull() ?: 7).coerceIn(1, 7), p[2].toIntOrNull() ?: 0, p[3].toIntOrNull() ?: 0,
            p.getOrNull(6)?.takeIf { SHARED_ID.matches(it) })
    }.take(20).toList()

    // Storage: one string per goal, fields split by US (0x1F), which cleanTitle never lets through.
    private const val SEP = '\u001F'

    fun encode(g: Goal): String =
        listOf(g.id, cleanTitle(g.title), clampPerWeek(g.perWeek), g.createdDay, g.done.sorted().joinToString(","),
            g.missed.sorted().joinToString(",")).joinToString(SEP.toString())

    fun decode(s: String): Goal? {
        val p = s.split(SEP)
        if (p.size < 5) return null
        val per = p[2].toIntOrNull() ?: return null
        val created = p[3].toLongOrNull() ?: return null
        val title = cleanTitle(p[1])
        if (p[0].isBlank() || title.isEmpty()) return null
        val done = p[4].split(',').mapNotNull { it.toLongOrNull() }.toSet()
        // The 6th field (red days) is absent in goals saved by 4.0.0 and older, which in turn ignore it.
        val missed = p.getOrNull(5).orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet() - done
        return Goal(p[0], title, clampPerWeek(per), created, done, missed)
    }
}
