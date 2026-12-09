package app.focusfence.dns

/**
 * What the Blocking tab's first screen says (plan 25 item 7): what is blocked, what is left today, what got blocked, where
 * the time went. Pure: the fragment reads the stores and the log, feeds them in, and only draws what comes back (the
 * words live in strings.xml).
 */
object BlockingSummary {
    /** "Adult and bypass blocked · 3 more lists · 12 sites · 2 apps": the numbers behind that line. */
    data class Glance(val extraLists: Int, val sites: Int, val apps: Int)

    fun glance(extraLists: Int, siteRules: Int, appRules: Int) = Glance(extraLists.coerceAtLeast(0), siteRules, appRules)

    /** One rule that has something to say about today. */
    sealed class Left {
        abstract val domain: String

        /** A daily time budget: [used] of [total] minutes. */
        data class Budget(override val domain: String, val used: Int, val total: Int) : Left() {
            val remaining get() = (total - used).coerceAtLeast(0)
            val exhausted get() = used >= total
        }

        /** A daily window. [blockedNow]; [changeAtMinute] is when that flips next (minute of the day, 0..1439). */
        data class Window(override val domain: String, val blockedNow: Boolean, val changeAtMinute: Int) : Left()

        /** A commitment: blocked until this instant (epoch millis). */
        data class Until(override val domain: String, val untilMs: Long) : Left()
    }

    /**
     * Budgets, windows and commitments, in that order and then by name. Always-blocked and path rules have no "left",
     * so they are not listed. Finished commitments are dropped. A budget that is used up still shows (it is the news).
     */
    fun timeLeft(rules: List<BlockRule>, usedMinutes: (String) -> Int, nowMinute: Int, nowMs: Long): List<Left> {
        val out = ArrayList<Left>()
        for (r in rules.sortedBy { it.domain }) {
            when {
                r.hasPathExceptions -> {}
                r.hasCommitment -> if (r.commitUntilEpochMillis > nowMs) out += Left.Until(r.domain, r.commitUntilEpochMillis)
                r.hasBudget -> out += Left.Budget(r.domain, usedMinutes(r.domain), r.budgetMinutes)
                r.isScheduled -> {
                    val now = r.activeAt(nowMinute)
                    out += Left.Window(r.domain, now, if (now) r.endMinute else r.startMinute)
                }
            }
        }
        return out.sortedBy { when (it) { is Left.Budget -> 0; is Left.Window -> 1; is Left.Until -> 2 } }
    }

    /** Sites the filter stopped today: how many openings, and the most-hit ones. */
    data class BlockedToday(val count: Int, val top: List<Pair<String, Int>>)

    /**
     * [entries] are [BlockHistory.entries] (one per visit, newest first). Today is `[dayStart, dayEnd)` in epoch millis.
     * The top list is by visits, then by lookups, then by name.
     */
    fun blockedToday(entries: List<BlockHistory.Entry>, dayStart: Long, dayEnd: Long, top: Int = 3): BlockedToday {
        val today = entries.filter { it.last in dayStart until dayEnd }
        val bySite = today.groupBy { it.site }
        val ranked = bySite.entries
            .sortedWith(compareByDescending<Map.Entry<String, List<BlockHistory.Entry>>> { it.value.size }
                .thenByDescending { e -> e.value.sumOf { it.count } }.thenBy { it.key })
            .take(top).map { it.key to it.value.size }
        return BlockedToday(today.size, ranked)
    }

    /**
     * Today's biggest apps: [usage] is foreground milliseconds per package (as [AppTime.apps] gives it); apps under
     * [minMs] are noise, and [skip] (this app, the launcher) is not listed.
     */
    fun topApps(usage: List<Pair<String, Long>>, skip: Set<String>, n: Int = 5, minMs: Long = 60_000L): List<Pair<String, Long>> =
        usage.filter { it.first !in skip && it.second >= minMs }.sortedByDescending { it.second }.take(n)
}
