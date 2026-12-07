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
        note(ctx, old, null)
    }

    fun toggle(ctx: Context, id: String, day: Long) {
        val today = today()
        save(ctx, all(ctx).map { if (it.id == id) Goals.toggle(it, day, today) else it })
        app.focusfence.sync.Sync.kick(ctx)
    }

    private fun note(ctx: Context, old: Goal?, new: Goal?) {
        val state = Goals.change(old, new) ?: return
        val detail = if (old != null && new != null && old.perWeek != new.perWeek) Goals.perWeekDetail(old.perWeek, new.perWeek) else null
        StrictStore.noteComponent(ctx, "goal", state, detail)
    }
}
