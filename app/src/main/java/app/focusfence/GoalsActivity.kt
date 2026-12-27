package app.focusfence

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.focusfence.data.GoalStore
import app.focusfence.databinding.ActivityGoalsBinding
import app.focusfence.databinding.DialogGoalBinding
import app.focusfence.databinding.ItemGoalBinding
import app.focusfence.dns.GuardPolicy
import app.focusfence.dns.Goals
import app.focusfence.dns.Goals.Goal
import app.focusfence.ui.StatusColors
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * The owner's goals (plan 23). Adding a goal, making one harder and ticking are free; removing, easing or rewording one
 * is a loosening, so it goes through the friction guard and partners are told (without the goal's text).
 */
class GoalsActivity : AppCompatActivity() {
    private lateinit var b: ActivityGoalsBinding
    /** Weeks back from this one that every goal's row shows (0 = this week). */
    private var weekBack = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityGoalsBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)
        supportActionBar?.setTitle(R.string.goals_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        b.toolbar.setNavigationOnClickListener { finish() }
        b.goalsAdd.setOnClickListener { editDialog(null) }
        b.weekPrev.setOnClickListener { weekBack++; render() }
        b.weekNext.setOnClickListener { if (weekBack > 0) weekBack--; render() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val goals = GoalStore.all(this)
        val today = GoalStore.today()
        b.goalsList.removeAllViews()
        // Back as far as the oldest goal began, so the arrows never page into weeks with nothing to show.
        val oldest = minOf(goals.minOfOrNull { it.createdDay } ?: today, today - (Goals.EDIT_DAYS - 1))
        val maxBack = ((Goals.weekStart(today) - Goals.weekStart(oldest)) / 7).toInt()
        weekBack = weekBack.coerceIn(0, maxBack)
        b.weekPrev.isEnabled = weekBack < maxBack
        b.weekPrev.alpha = if (b.weekPrev.isEnabled) 1f else 0.3f
        b.weekNext.isEnabled = weekBack > 0
        b.weekNext.alpha = if (b.weekNext.isEnabled) 1f else 0.3f
        val ws = Goals.weekStart(today) - 7L * weekBack
        val fmt = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
        b.weekLabel.text = getString(R.string.goals_week_range,
            LocalDate.ofEpochDay(ws).format(fmt), LocalDate.ofEpochDay(ws + 6).format(fmt))
        for (g in goals) b.goalsList.addView(card(g, today))
        b.goalsEmpty.visibility = if (goals.isEmpty()) View.VISIBLE else View.GONE
        b.goalsAdd.isEnabled = goals.size < Goals.MAX_GOALS
    }

    private fun card(g: Goal, today: Long): View {
        val c = ItemGoalBinding.inflate(layoutInflater, b.goalsList, false)
        c.goalTitle.text = g.title
        c.goalProgress.text = progress(g, today)
        val cheer = app.focusfence.data.ReplyStore.latestFor(this, "goal:" + g.id, System.currentTimeMillis())
        c.goalCheer.visibility = if (cheer == null) android.view.View.GONE else android.view.View.VISIBLE
        if (cheer != null) c.goalCheer.text = getString(R.string.goal_cheered,
            cheer.note?.let { "${cheer.text} “$it”" } ?: cheer.text, android.text.format.DateUtils.getRelativeTimeSpanString(cheer.t))
        days(c.goalDays, g, today)
        val done = today in g.done
        c.goalDone.setText(if (done) R.string.goal_done_today else R.string.goal_mark_today)
        c.goalDone.setIconResource(if (done) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
        c.goalDone.setOnClickListener { GoalStore.toggle(this, g.id, today); render() }
        c.goalMenu.setOnClickListener { v ->
            PopupMenu(this, v).apply {
                menu.add(0, 1, 0, R.string.goal_edit)
                menu.add(0, 2, 1, R.string.goal_remove)
                setOnMenuItemClickListener { item ->
                    if (item.itemId == 1) editDialog(g) else { GoalStore.remove(this@GoalsActivity, g.id); render() }
                    true
                }
            }.show()
        }
        return c.root
    }

    private fun progress(g: Goal, today: Long): String {
        val streak = Goals.streak(g, today)
        val head = if (g.daily) getString(R.string.goal_every_day)
        else getString(R.string.goal_week_count, Goals.weekCount(g, today), g.perWeek)
        val tail = when {
            streak == 0 -> null
            g.daily -> resources.getQuantityString(R.plurals.goal_streak_days, streak, streak)
            else -> resources.getQuantityString(R.plurals.goal_streak_weeks, streak, streak)
        }
        return if (tail == null) head else "$head · $tail"
    }

    /**
     * Monday to Sunday of the shown week as circles: green with a check (done), red with a cross (missed), a dashed
     * outline (not marked). The shapes carry the meaning as well as the colours. Days in the last week
     * ([Goals.canSet]) can be tapped: blank, green, red, blank.
     */
    private fun days(row: LinearLayout, g: Goal, today: Long) {
        val ws = Goals.weekStart(today) - 7L * weekBack
        val good = StatusColors.good(row)
        val onGood = MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnPrimary)
        val bad = StatusColors.bad(row)
        val onBad = StatusColors.onBad(row)
        val muted = MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurfaceVariant)
        val outline = MaterialColors.getColor(row, com.google.android.material.R.attr.colorOutline)
        val density = resources.displayMetrics.density
        val size = (36 * density).toInt()
        row.removeAllViews()
        for (i in 0..6) {
            val day = ws + i
            val date = LocalDate.ofEpochDay(day)
            val mark = Goals.mark(g, day, today)
            val editable = Goals.canSet(g, day, today)
            val inGoal = day >= g.createdDay && day <= today
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val label = TextView(this).apply {
                text = date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()) + " " + date.dayOfMonth
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelSmall)
                setTextColor(muted)
                if (day == today) setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            val dot = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply { topMargin = size / 6 }
                gravity = Gravity.CENTER
                text = when (mark) { Goals.Mark.DONE -> "✓"; Goals.Mark.MISSED -> "✕"; Goals.Mark.BLANK -> "" }
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    when (mark) {
                        Goals.Mark.DONE -> setColor(good)
                        Goals.Mark.MISSED -> setColor(bad)
                        Goals.Mark.BLANK -> {
                            setColor(android.graphics.Color.TRANSPARENT)
                            setStroke((2 * density).toInt(), outline, 6 * density, 4 * density)
                        }
                    }
                    // Today gets a second, solid ring colour so it is findable in any state.
                    if (day == today && mark != Goals.Mark.BLANK) setStroke((2 * density).toInt(), MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurface))
                }
                setTextColor(when (mark) { Goals.Mark.DONE -> onGood; Goals.Mark.MISSED -> onBad; Goals.Mark.BLANK -> muted })
                alpha = if (editable) 1f else if (!inGoal) 0.35f else 0.6f
                val name = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " +
                    date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))
                contentDescription = getString(
                    when (mark) {
                        Goals.Mark.DONE -> if (editable) R.string.goal_day_done else R.string.goal_day_locked_done
                        Goals.Mark.MISSED -> when {
                            !editable -> R.string.goal_day_locked_missed
                            // The next tap: an old daily day can't go back to blank, so it goes green.
                            Goals.mark(Goals.cycle(g, day, today), day, today) == Goals.Mark.DONE -> R.string.goal_day_missed_late
                            else -> R.string.goal_day_missed
                        }
                        Goals.Mark.BLANK -> if (editable) R.string.goal_day_blank else R.string.goal_day_locked_blank
                    }, name)
                if (editable) {
                    isClickable = true
                    setOnClickListener { GoalStore.cycle(this@GoalsActivity, g.id, day); render() }
                }
            }
            cell.addView(label); cell.addView(dot)
            row.addView(cell)
        }
    }

    private fun editDialog(g: Goal?) {
        val d = DialogGoalBinding.inflate(layoutInflater)
        d.goalTitleInput.setText(g?.title.orEmpty())
        val chosen = g?.perWeek ?: 7
        for (n in 1..7) {
            val chip = Chip(this).apply {
                id = View.generateViewId()
                tag = n
                text = if (n == 7) getString(R.string.goal_every_day) else getString(R.string.goal_n_a_week, n)
                isCheckable = true
                isChecked = n == chosen
            }
            d.goalOften.addView(chip)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (g == null) R.string.goals_add else R.string.goal_edit)
            .setView(d.root)
            .setPositiveButton(R.string.goal_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = Goals.cleanTitle(d.goalTitleInput.text?.toString().orEmpty())
                if (title.isEmpty()) { d.goalTitleLayout.error = getString(R.string.goal_title_needed); return@setOnClickListener }
                val per = d.goalOften.findViewById<Chip>(d.goalOften.checkedChipId)?.tag as? Int ?: 7
                dialog.dismiss()
                if (g == null) { GoalStore.add(this, title, per); render(); return@setOnClickListener }
                val change = Goals.change(g, g.copy(title = title, perWeek = per))
                val save = { GoalStore.edit(this, g.id, title, per); render() }
                // No wait or partner OK (owner's call, 2026-12-13), like removing: partners hear about an easier or
                // reworded goal at once instead (GoalStore.edit's record).
                save()
            }
        }
        dialog.show()
    }
}
