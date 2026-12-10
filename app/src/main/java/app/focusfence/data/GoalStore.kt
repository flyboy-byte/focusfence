package app.focusfence.data

import android.content.Context
import app.focusfence.data.StrictStore
import app.focusfence.dns.Goals
import app.focusfence.dns.Goals.Goal
import java.time.LocalDate

/**
 * The owner's goals (plan 23), in their own prefs file: no service reads them, only the screens and the report.
 * Every change partners should hear about writes a `svc goal` record without the goal's text ([Goals]); ticks just
 * kick a sync so the report is fresh.
 */
object GoalStore {
    private const val PREFS = "focusfence_goals"
    private const val KEY = "goals"
    /** Goals are kept in order, one string, records split by RS (0x1E), which titles can't contain. */
    private const val RS = '\u001E'

    fun today(): Long = LocalDate.now().toEpochDay()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Goal> =
        prefs(ctx).getString(KEY, "").orEmpty().split(RS).filter { it.isNotEmpty() }.mapNotNull(Goals::decode)

    private fun save(ctx: Context, goals: List<Goal>) {
        prefs(ctx).edit().putString(KEY, goals.joinToString(RS.toString()) { Goals.encode(it) }).apply()
        app.focusfence.ui.StatusWidget.refresh(ctx.applicationContext)
    }

    fun get(ctx: Context, id: String) = all(ctx).firstOrNull { it.id == id }

    /** Adds [title] as a new goal; null when the list is full or the title empty. */
    fun add(ctx: Context, title: String, perWeek: Int): Goal? {
        val list = all(ctx)
        val clean = Goals.cleanTitle(title)
        if (clean.isEmpty() || list.size >= Goals.MAX_GOALS) return null
        val g = Goal(java.util.UUID.randomUUID().toString().take(12), clean, Goals.clampPerWeek(perWeek), today())
        save(ctx, list + g)
        note(ctx, null, g)
        return g
    }

    /** Changes a goal's text or how often. Callers put an easing or rewording behind the EASE_GOAL guard. */
    fun edit(ctx: Context, id: String, title: String, perWeek: Int) {
        val list = all(ctx)
        val old = list.firstOrNull { it.id == id } ?: return
        val clean = Goals.cleanTitle(title).ifEmpty { old.title }
        val new = old.copy(title = clean, perWeek = Goals.clampPerWeek(perWeek))
        save(ctx, list.map { if (it.id == id) new else it })
        note(ctx, old, new)
    }

    fun remove(ctx: Context, id: String) {
        val list = all(ctx)
        val old = list.firstOrNull { it.id == id } ?: return
        save(ctx, list.filter { it.id != id })
        prefs(ctx).edit().remove("told_$id").apply()
        note(ctx, old, null)
    }

    /** Home's and the Goals card's one tap: green, or back to blank. */
    fun toggle(ctx: Context, id: String, day: Long) = change(ctx, id) { g, today -> Goals.toggle(g, day, today) }

    /** A tap on a day in the Goals screen: blank, green, red, blank. */
    fun cycle(ctx: Context, id: String, day: Long) = change(ctx, id) { g, today -> Goals.cycle(g, day, today) }

    private fun change(ctx: Context, id: String, how: (Goal, Long) -> Goal) {
        val today = today()
        val old = get(ctx, id) ?: return
        val new = how(old, today)
        if (new == old) return
        save(ctx, all(ctx).map { if (it.id == id) new else it })
        milestone(ctx, old, new, today)
        app.focusfence.sync.Sync.kick(ctx)
    }

    /**
     * Plan 23: a streak milestone (7 days, 4 weeks, …) is a partner alert, once per run, so partners can cheer. The
     * highest told so far is kept with the run's first day ("milestone|runStart"), so ticking today off and on again
     * tells nobody twice.
     */
    private fun milestone(ctx: Context, old: Goal, new: Goal, today: Long) {
        val run = Goals.runStart(new, today) ?: return
        val key = "told_${new.id}"
        val told = prefs(ctx).getString(key, "").orEmpty().split('|')
        val already = if (told.getOrNull(1)?.toLongOrNull() == run) told[0].toIntOrNull() ?: 0 else 0
        val m = Goals.milestone(new, Goals.streak(old, today), Goals.streak(new, today), already) ?: return
        prefs(ctx).edit().putString(key, "$m|$run").apply()
        StrictStore.noteComponent(ctx, "goal", Goals.STREAK, Goals.streakDetail(m, new.daily))
    }

    private fun note(ctx: Context, old: Goal?, new: Goal?) {
        val state = Goals.change(old, new) ?: return
        val detail = if (old != null && new != null && old.perWeek != new.perWeek) Goals.perWeekDetail(old.perWeek, new.perWeek) else null
        StrictStore.noteComponent(ctx, "goal", state, detail)
    }
}
