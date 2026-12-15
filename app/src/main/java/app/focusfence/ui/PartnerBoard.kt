package app.focusfence.ui

import android.content.Context
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import app.focusfence.R
import app.focusfence.dns.AlertKind
import app.focusfence.dns.Goals
import app.focusfence.dns.PartnerView
import app.focusfence.dns.PartnerView.State
import app.focusfence.dns.Replies
import com.google.android.material.R as M
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

/**
 * The partner screen's pieces (plan 29 A, layout A): one big card for whoever comes first, then everyone as rows; with
 * one person, the card is theirs and what happened sits under it. Draws what it's given and knows no store or network,
 * so the gallery test can show every state in every theme.
 */
class PartnerBoard(private val ctx: Context, private val now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
                   /** The screen just opened and a read is on its way: old news says "checking", not "couldn't". */ checking: Boolean = false) {
    private val words = PartnerWords(ctx, now, zone, checking)

    /** What a tap does; the gallery leaves them empty. */
    class Actions(val report: (Int) -> Unit = {}, val person: (Int) -> Unit = {}, val reply: (Int, Replies.Kind, String) -> Unit = { _, _, _ -> })

    /** [people] as stored; taps give back that index. */
    fun everyone(into: LinearLayout, people: List<PartnerView.Person>, act: Actions) {
        val order = PartnerView.sorted(people)
        val first = order.first()
        if (first.state == State.CLEAR) {
            into.add(hero(State.CLEAR, null, ctx.getString(R.string.ph_all_clear), ctx.resources.getQuantityString(R.plurals.ph_all_clear_sub, people.size, people.size)), 4)
        } else {
            val i = people.indexOf(first)
            into.add(hero(first.state, first.name, words.named(first), words.under(first), buttons = flow(listOfNotNull(
                onHero(ctx.getString(reportLabel(first.state)), first.state, true) { act.report(i) },
                PartnerView.replies(first.state).firstOrNull()?.let { k -> onHero(k.label, first.state, false) { act.reply(i, k, about(first)) } },
            ))), 4)
        }
        into.add(header(ctx.getString(R.string.ph_this_week)), 8)
        into.add(group(order.map { p -> row(p, p === first) { act.person(people.indexOf(p)) } }), 0)
    }

    fun one(into: LinearLayout, p: PartnerView.Person, goals: List<Goals.Shared>, filterOn: Boolean?, act: Actions) {
        val meta = listOfNotNull(
            ctx.getString(R.string.ph_filter_on).takeIf { filterOn == true && (p.state == State.LOOK || p.state == State.CLEAR) },
            words.checkedIn(p).takeIf { it != words.under(p) },
            ctx.getString(R.string.ph_gap_theirs).takeIf { p.state == State.SILENT },
        ).joinToString(" ")
        val known = p.state != State.WAITING && p.state != State.GONE
        into.add(hero(p.state, p.name, words.headline(p), words.under(p), strip = if (known) strip(p, 32, false) else null, meta = meta), 4)

        when (p.state) {
            State.SILENT -> lines(into, R.string.ph_means, R.string.ph_means_silent_1, R.string.ph_means_silent_2)
            State.OFF -> lines(into, R.string.ph_means, R.string.ph_means_off_1, R.string.ph_means_off_2)
            State.UNREACHED -> if (!words.checking) lines(into, R.string.ph_means, R.string.ph_means_unreached)
            else -> Unit
        }
        // A filter that is off now is the card itself.
        val items = p.items.filterNot { p.state == State.OFF && it.kind == AlertKind.OFF && it.offMin == null }
        if (known && items.isNotEmpty()) {
            into.add(header(ctx.getString(R.string.ph_this_week)), 8)
            into.add(group(items.take(8).map(::event)), 0)
        }
        if (known && goals.isNotEmpty()) {
            into.add(header(ctx.getString(R.string.ph_goals)), 8)
            into.add(group(goals.map { g -> goal(g) { id -> act.reply(0, Replies.Kind.CHEER, "goal:$id") } }), 0)
        }
        val replies = PartnerView.replies(p.state)
        if (replies.isNotEmpty()) {
            into.add(header(ctx.getString(R.string.ph_say)), 8)
            into.add(flow(replies.map { k -> tonal(k.label) { act.reply(0, k, about(p)) } }), 0)
        }
        into.add(wide(ctx.getString(reportLabel(p.state)), p.state == State.LOOK || p.state == State.OFF) { act.report(0) }, 20)
    }

    private fun about(p: PartnerView.Person) = if (p.state == State.LOOK) p.top?.let { "alert:${it.t}" }.orEmpty() else ""

    private fun reportLabel(s: State) = when (s) {
        State.SILENT, State.UNREACHED -> R.string.ph_open_last
        State.WAITING, State.GONE -> R.string.ph_open_details
        else -> R.string.ph_open
    }

    private fun lines(into: LinearLayout, title: Int, vararg texts: Int) {
        into.add(header(ctx.getString(title)), 8)
        into.add(group(texts.map { r -> text(ctx.getString(r), M.attr.textAppearanceBodyMedium).apply { setPadding(dp(16), dp(14), dp(16), dp(14)) } }), 0)
    }

    private fun roles(s: State): Pair<Int, Int> = when (s) {
        State.CLEAR -> M.attr.colorPrimaryContainer to M.attr.colorOnPrimaryContainer
        State.LOOK -> M.attr.colorTertiaryContainer to M.attr.colorOnTertiaryContainer
        State.OFF -> M.attr.colorErrorContainer to M.attr.colorOnErrorContainer
        else -> M.attr.colorSurfaceContainerHighest to M.attr.colorOnSurface
    }

    private fun hero(s: State, name: String?, title: String, sub: String, buttons: View? = null, strip: View? = null, meta: String = ""): View =
        MaterialCardView(ctx).apply {
            val (fill, ink) = roles(s).let { color(it.first) to color(it.second) }
            val out = TypedValue()
            if (ctx.theme.resolveAttribute(R.attr.ffHeroCorner, out, true)) radius = out.getDimension(resources.displayMetrics)
            setCardBackgroundColor(fill); strokeWidth = 0; cardElevation = 0f
            addView(column().apply {
                setPadding(dp(20), dp(22), dp(20), dp(20))
                addView(LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    contentDescription = "$title. $sub"
                    addView(if (name == null) MarkView(ctx, Mark.of(s), dp(56)) else AvatarView(ctx, name, Mark.of(s), dp(64)))
                    addView(column().apply {
                        addView(text(title, M.attr.textAppearanceHeadlineSmall, ink).apply { ViewCompat.setAccessibilityHeading(this, true); setTypeface(typeface, android.graphics.Typeface.BOLD) })
                        if (sub.isNotEmpty()) addView(text(sub, M.attr.textAppearanceBodyLarge, ink))
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
                })
                strip?.let { add(it, 18) }
                if (meta.isNotEmpty()) add(text(meta, M.attr.textAppearanceBodyMedium, ink), 14)
                buttons?.let { add(it, 14) }
            })
        }

    /** Seven days, oldest first: on the big card with day names, in a row with letters. */
    private fun strip(p: PartnerView.Person, size: Int, short: Boolean): View = LinearLayout(ctx).apply {
        contentDescription = words.daysSpoken(p)
        isFocusable = !short
        val ink = if (short) color(M.attr.colorOnSurfaceVariant) else color(roles(p.state).second)
        p.days.forEachIndexed { n, d ->
            val last = n == PartnerView.DAYS - 1
            addView(column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(MarkView(ctx, Mark.of(d), dp(size)))
                add(text(words.dayLetter(n, short), M.attr.textAppearanceLabelMedium, ink).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    maxLines = 1; gravity = Gravity.CENTER
                    if (last) setTypeface(typeface, android.graphics.Typeface.BOLD)
                }, 4)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun row(p: PartnerView.Person, lead: Boolean, onClick: () -> Unit): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(12), dp(14))
        val line = words.row(p, lead)
        contentDescription = "${p.name}. $line ${words.daysSpoken(p)}"
        addView(AvatarView(ctx, p.name, Mark.of(p.state), dp(48)))
        addView(column().apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(text(p.name, M.attr.textAppearanceTitleMedium))
            addView(text(line, M.attr.textAppearanceBodyMedium, color(if (p.state == State.CLEAR) M.attr.colorOnSurfaceVariant else M.attr.colorOnSurface)))
            if (p.state != State.WAITING && p.state != State.GONE) add(strip(p, 18, true), 8)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(16); marginEnd = dp(8) })
        addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ColorStateList.valueOf(color(M.attr.colorOnSurfaceVariant))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(20), dp(20)))
        setOnClickListener { onClick() }
    }

    private fun event(i: PartnerView.Item): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        isFocusable = true
        contentDescription = "${words.title(i)}. ${words.whenAt(i.t)}"
        addView(MarkView(ctx, when (i.kind) { AlertKind.GOOD -> Mark.OK; AlertKind.OFF -> Mark.OFF; else -> Mark.LOOK }, dp(32)))
        addView(column().apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(text(words.title(i), M.attr.textAppearanceBodyLarge))
            addView(text(words.whenAt(i.t), M.attr.textAppearanceBodySmall, color(M.attr.colorOnSurfaceVariant)))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
    }

    private fun goal(g: Goals.Shared, cheer: (String) -> Unit): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(10), dp(12), dp(10))
        addView(column().apply {
            addView(text(g.title, M.attr.textAppearanceBodyLarge))
            addView(text(ctx.getString(R.string.ph_goal_week, g.week, g.perWeek), M.attr.textAppearanceBodySmall, color(M.attr.colorOnSurfaceVariant)))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (g.id != null) addView(tonal(ctx.getString(R.string.ph_cheer)) { cheer(g.id) }.apply { contentDescription = ctx.getString(R.string.ph_cheer_spoken, g.title) })
    }

    // ---- shared pieces, used by the screen too ----

    fun tile(title: String, sub: String?, mark: Mark? = null, onClick: () -> Unit): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        mark?.let { addView(MarkView(ctx, it, dp(28)), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(14) }) }
        addView(column().apply {
            addView(text(title, M.attr.textAppearanceTitleMedium))
            if (sub != null) addView(text(sub, M.attr.textAppearanceBodyMedium, color(M.attr.colorOnSurfaceVariant)))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        setOnClickListener { onClick() }
    }

    fun group(views: List<View>): LinearLayout = column().apply {
        views.forEach { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        Tiles.group(this)
    }

    fun header(s: String): View = text(s, M.attr.textAppearanceTitleSmall, color(M.attr.colorOnSurfaceVariant)).apply {
        setPadding(dp(8), dp(8), dp(8), dp(8)); ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun onHero(label: String, s: State, strong: Boolean, onClick: () -> Unit): MaterialButton {
        val (fill, ink) = roles(s).let { color(it.first) to color(it.second) }
        return MaterialButton(ctx).apply {
            text = label
            backgroundTintList = ColorStateList.valueOf(if (strong) ink else ColorUtils.compositeColors(ColorUtils.setAlphaComponent(ink, 0x28), fill))
            setTextColor(if (strong) fill else ink)
            setOnClickListener { onClick() }
        }
    }

    private fun tonal(label: String, onClick: () -> Unit) = MaterialButton(ctx, null, M.attr.materialButtonTonalStyle).apply {
        text = label
        setOnClickListener { onClick() }
    }

    fun wide(label: String, strong: Boolean, onClick: () -> Unit): View =
        (if (strong) MaterialButton(ctx) else MaterialButton(ctx, null, M.attr.materialButtonTonalStyle)).apply {
            text = label
            minHeight = dp(52)
            setOnClickListener { onClick() }
        }

    /** Wraps to a second line when names and large text don't fit on one. */
    private fun flow(views: List<View>): View = com.google.android.material.chip.ChipGroup(ctx).apply {
        chipSpacingHorizontal = dp(8); chipSpacingVertical = 0
        views.forEach { addView(it) }
    }

    fun text(s: String, look: Int, ink: Int = color(M.attr.colorOnSurface)) = TextView(ctx).apply {
        val out = TypedValue()
        if (ctx.theme.resolveAttribute(look, out, true)) setTextAppearance(out.resourceId)
        // A theme's own display font can report lines too tight to read once a headline wraps.
        val least = kotlin.math.ceil(textSize * 1.2f).toInt()
        if (lineHeight < least) androidx.core.widget.TextViewCompat.setLineHeight(this, least)
        text = s
        setTextColor(ink)
    }

    fun column() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun LinearLayout.add(v: View, top: Int) = addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
    private fun color(a: Int) = MaterialColors.getColor(ctx, a, 0)
    fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
}
