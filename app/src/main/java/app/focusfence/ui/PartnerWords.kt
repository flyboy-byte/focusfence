package app.focusfence.ui

import android.content.Context
import android.text.format.DateFormat
import app.focusfence.R
import app.focusfence.dns.PartnerView
import app.focusfence.dns.PartnerView.State
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** What the partner screen says: what happened, where, when and how often. Never "needs a look" without the what. */
class PartnerWords(private val ctx: Context, private val now: Long, private val zone: ZoneId = ZoneId.systemDefault(), val checking: Boolean = false) {
    private val locale: Locale = ctx.resources.configuration.locales[0] ?: Locale.getDefault()
    private val today = PartnerView.day(now, zone)

    private fun clock(t: Long) = DateFormat.getTimeFormat(ctx).apply { timeZone = java.util.TimeZone.getTimeZone(zone) }.format(Date(t))

    /** "today", "yesterday", "Monday", or a date past a week. */
    private fun dayName(t: Long): String {
        val d = PartnerView.day(t, zone)
        return when {
            d == today -> ctx.getString(R.string.ph_today)
            d == today.minusDays(1) -> ctx.getString(R.string.ph_yesterday)
            d.isAfter(today.minusDays(7)) -> d.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            else -> DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale).format(Instant.ofEpochMilli(t).atZone(zone))
        }
    }

    private fun whenIn(t: Long) = ctx.getString(R.string.ph_when, dayName(t), clock(t))

    /** "Today, 9:21 AM", to stand on its own or start a sentence. */
    fun whenAt(t: Long) = whenIn(t).replaceFirstChar { it.titlecase(locale) }

    /** A title inside a sentence. Only this app's own wording loses its capital; an app's name keeps it. */
    private fun mid(i: PartnerView.Item) = title(i).let { t -> if (OWN.any(t::startsWith)) t.replaceFirstChar { it.lowercase(Locale.ENGLISH) } else t }

    fun named(p: PartnerView.Person): String {
        val h = if (p.state == State.LOOK && p.top != null) mid(p.top) else headline(p).replaceFirstChar { it.lowercase(locale) }
        return ctx.getString(R.string.ph_named, p.name, h)
    }

    fun span(ms: Long): String {
        val min = (ms / 60_000).toInt().coerceAtLeast(1)
        val (res, n) = when {
            min < 120 -> R.plurals.ph_min to min
            min < 48 * 60 -> R.plurals.ph_hours to min / 60
            else -> R.plurals.ph_days to min / (24 * 60)
        }
        return ctx.resources.getQuantityString(res, n, n)
    }

    fun title(i: PartnerView.Item): String = when {
        i.offMin != null -> ctx.getString(R.string.ph_off_back, span(i.offMin * 60_000L))
        i.count > 1 -> ctx.getString(R.string.ph_times, i.title, i.count)
        else -> i.title
    }

    fun headline(p: PartnerView.Person): String = when (p.state) {
        State.OFF -> ctx.getString(R.string.ph_h_off, span(now - (p.offSince ?: now)))
        State.SILENT -> if (p.lastSeenMs > 0) ctx.getString(R.string.ph_h_silent, span(now - p.lastSeenMs)) else ctx.getString(R.string.ph_h_silent_unknown)
        State.UNREACHED -> ctx.getString(if (checking) R.string.ph_h_checking else R.string.ph_h_unreached)
        State.WAITING -> ctx.getString(R.string.ph_h_waiting)
        State.GONE -> ctx.getString(R.string.seen_gone_title)
        State.LOOK -> p.top?.let(::title).orEmpty()
        State.CLEAR -> if (p.top == null) ctx.getString(R.string.ph_clear) else ctx.getString(R.string.ph_clear_since, dayName(p.top.t))
    }

    fun under(p: PartnerView.Person): String = when (p.state) {
        State.OFF -> ctx.getString(R.string.ph_s_off, whenIn(p.offSince ?: now))
        State.SILENT -> if (p.lastSeenMs > 0) ctx.getString(R.string.ph_s_silent, whenIn(p.lastSeenMs)) else ""
        State.UNREACHED -> if (p.lastFetchMs > 0) ctx.getString(R.string.ph_s_unreached, whenIn(p.lastFetchMs)) else if (checking) "" else ctx.getString(R.string.ph_s_unreached_never)
        State.WAITING -> ctx.getString(R.string.ph_s_waiting, p.name)
        State.GONE -> ctx.getString(R.string.seen_gone_body, p.name)
        State.LOOK -> listOfNotNull(p.top?.let { ctx.getString(R.string.ph_sentence, whenAt(it.t)) },
            ctx.resources.getQuantityString(R.plurals.ph_same, p.sameThisWeek, p.sameThisWeek).takeIf { p.sameThisWeek > 1 }).joinToString(" ")
        State.CLEAR -> p.top?.let { ctx.getString(R.string.ph_last_was, mid(it)) } ?: checkedIn(p).orEmpty()
    }

    fun checkedIn(p: PartnerView.Person): String? =
        if (p.lastSeenMs <= 0 || p.state == State.SILENT || p.state == State.UNREACHED) null
        else ctx.getString(R.string.ph_checked_in, span(now - p.lastSeenMs))

    /** A person's row: the week's two latest problems by day, or that there were none. [lead]: the big card says the latest. */
    fun row(p: PartnerView.Person, lead: Boolean): String {
        val all = p.items.filter { it.kind != app.focusfence.dns.AlertKind.GOOD }
        val news = if (lead && all.size > 1) all - listOfNotNull(p.top).toSet() else all
        return when (p.state) {
            State.OFF, State.SILENT, State.UNREACHED, State.WAITING, State.GONE -> ctx.getString(R.string.ph_sentence, headline(p))
            State.LOOK -> news.take(2).joinToString(" ") { ctx.getString(R.string.ph_row_item, title(it), dayName(it.t)) }
            State.CLEAR -> news.firstOrNull()?.let { ctx.getString(R.string.ph_row_last, dayName(it.t), mid(it)) } ?: ctx.getString(R.string.ph_row_clear)
        }
    }

    fun dayLetter(n: Int, short: Boolean): String {
        val d = today.minusDays((PartnerView.DAYS - 1 - n).toLong())
        return if (!short && n == PartnerView.DAYS - 1) ctx.getString(R.string.ph_today_label)
        else d.dayOfWeek.getDisplayName(if (short) TextStyle.NARROW_STANDALONE else TextStyle.SHORT_STANDALONE, locale)
    }

    /** The week strip read aloud: "Monday: all clear. …" */
    fun daysSpoken(p: PartnerView.Person): String = p.days.mapIndexed { n, d ->
        val name = today.minusDays((PartnerView.DAYS - 1 - n).toLong()).dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        ctx.getString(R.string.ph_day_spoken, name, ctx.getString(when (d) {
            PartnerView.Day.CLEAR -> R.string.ph_day_clear
            PartnerView.Day.LOOK -> R.string.ph_day_look
            PartnerView.Day.OFF -> R.string.ph_day_off
            PartnerView.Day.NONE -> R.string.ph_day_none
        }))
    }.joinToString(" ")

    private companion object { val OWN = listOf("Explicit words", "Tried blocked", "Flagged picture", "Website filter", "Phone went quiet", "Strict mode") }
}
