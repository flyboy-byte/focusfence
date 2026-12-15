package app.focusfence.dns

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The simple app for someone who is only a partner (2026-12-13; redrawn 2026-12-15, plan 29 A): the people they support,
 * no tabs, no setup. Pure so the rules are tested; MainActivity and the partner screens supply the state.
 *
 * Two promises: a person is never shown as fine on old news (this phone must have read their alerts within [STALE_MS],
 * and their phone must be checking in), and every line says what happened, not that "something" did.
 */
object PartnerView {
    /** Older than this and the screen says it couldn't check, whatever the last news was. Sync runs every 15 minutes. */
    const val STALE_MS = 60 * 60_000L
    const val DAYS = 7
    /** How many alert lines a phone keeps per person (`SyncWorker.serverFeed`): a full list may not reach back a week. */
    const val KEPT = 50

    /**
     * Whether to show the partner screen instead of the full app. On its own, never once this phone protects itself (it
     * has its own device on a server, or the filter is on) or its owner asked for the full app; then when it follows
     * someone's report or its owner said at first run they're here to support someone. [chosePartner] is the owner
     * turning it on in Settings (2026-12-13): that wins while they follow anyone, even on a protected phone, whose
     * filter and checks keep running.
     */
    fun show(ownDevice: Boolean, filterOn: Boolean, choseFull: Boolean, reports: Int, choseSupport: Boolean,
             chosePartner: Boolean = false): Boolean = when {
        chosePartner && reports > 0 -> true
        else -> !ownDevice && !filterOn && !choseFull && (reports > 0 || choseSupport)
    }

    /** In order of who to show first. */
    enum class State { OFF, SILENT, LOOK, UNREACHED, WAITING, GONE, CLEAR }

    enum class Day { CLEAR, LOOK, OFF, NONE }

    /** What this phone knows about one report. [online] and [lastSeenMs] are the server's word at [lastFetchMs]. */
    data class Input(
        val name: String, val alerts: List<Pair<Long, String>>, val keyReady: Boolean, val linkGone: Boolean,
        val addedMs: Long, val lastFetchMs: Long, val online: Boolean = true, val lastSeenMs: Long = 0,
    )

    /** One thing that happened. [title] is short and specific; [count] the same news again that day; [offMin] for a filter that came back. */
    data class Item(val t: Long, val title: String, val kind: AlertKind, val count: Int = 1, val offMin: Int? = null)

    /**
     * [items]: this week's news, newest first. [top]: the one to lead with. [sameThisWeek]: how many times [top]'s kind
     * of news came this week, in any app.
     */
    data class Person(val name: String, val state: State, val items: List<Item>, val top: Item?, val sameThisWeek: Int,
                      val days: List<Day>, val offSince: Long?, val lastSeenMs: Long, val lastFetchMs: Long)

    fun person(i: Input, now: Long, zone: ZoneId): Person {
        val today = day(now, zone)
        val first = today.minusDays(DAYS - 1L)
        val alerts = i.alerts.sortedBy { it.first }
        val weekStart = first.atStartOfDay(zone).toInstant().toEpochMilli()
        val items = items(alerts, zone).filter { it.t >= weekStart }
        val off = Digest.filterOffSince(alerts)
        val recent = items.firstOrNull { it.kind.needs && !day(it.t, zone).isBefore(today.minusDays(1)) }
        val state = when {
            i.linkGone -> State.GONE
            !i.keyReady -> State.WAITING
            now - i.lastFetchMs > STALE_MS -> State.UNREACHED
            !i.online -> State.SILENT
            off != null -> State.OFF
            recent != null -> State.LOOK
            else -> State.CLEAR
        }
        val top = recent ?: items.firstOrNull { it.kind.needs }
        return Person(i.name, state, items, top, if (top == null) 0 else items.filter { family(it) == family(top) }.sumOf { it.count },
            days(i, alerts, first, zone, off).let { d ->
                // Read only part of today, and long enough ago to say so: not a clear day yet.
                if (state == State.UNREACHED && d.last() == Day.CLEAR) d.dropLast(1) + Day.NONE else d
            }, off, i.lastSeenMs, i.lastFetchMs)
    }

    private val AlertKind.needs get() = this == AlertKind.LOOK || this == AlertKind.OFF || this == AlertKind.SILENT

    /** "Explicit words in Chrome" and "in Reddit" are the same kind of news. */
    private fun family(i: Item) = i.title.substringBefore(" in ").substringBefore(" (").replace(Regex("\\d+"), "#")

    /** Newest first. A filter that came back is one line with how long it was off; housekeeping isn't news here. */
    private fun items(alerts: List<Pair<Long, String>>, zone: ZoneId): List<Item> {
        val out = ArrayList<Item>()
        var openOff = -1
        for ((t, text) in alerts) {
            val kind = AlertKind.of(text)
            if (AlertKind.filterBack(text)) {
                if (openOff >= 0) out[openOff] = out[openOff].copy(offMin = ((t - out[openOff].t) / 60_000).toInt().coerceAtLeast(1))
                openOff = -1
                continue
            }
            if (kind == AlertKind.INFO || AlertKind.phoneBack(text)) continue
            if (kind == AlertKind.OFF && openOff >= 0) continue // "still off after 4 h" is the same stretch
            val title = title(text)
            val same = out.indexOfLast { it.title == title && it.kind == kind && day(it.t, zone) == day(t, zone) }
            if (same >= 0 && kind != AlertKind.OFF) { out[same] = out[same].copy(t = t, count = out[same].count + 1); continue }
            out += Item(t, title, kind)
            if (kind == AlertKind.OFF) openOff = out.lastIndex
        }
        return out.sortedByDescending { it.t }
    }

    private val WORDS = Regex("^Explicit words on screen")
    private val BLOCKED = Regex("^Tried to open blocked (.+) sites (\\d+) times in 10 minutes$")
    private val SHOT = Regex("^A screenshot was flagged and sent to you blurred(?: \\((.+)\\))?\\. Open the report to see it\\.$")
    private val SHARED = Regex("^Shared a blurred screenshot with you(?: \\((.+)\\))?\\. Open the report to see it\\.$")
    private val SILENT = Regex("^The phone hasn't checked in for ([^.]+)\\..*$")

    /** The alert's own words, shortened for a line on a phone. Anything not known here is shown as it came. */
    fun title(text: String): String {
        BLOCKED.find(text)?.let { return "Tried blocked ${it.groupValues[1].lowercase()} sites ${it.groupValues[2]} times" }
        SHOT.find(text)?.let { m -> return "Flagged picture" + m.groupValues[1].let { if (it.isEmpty()) "" else " ($it)" } }
        SHARED.find(text)?.let { m -> return "Shared a picture with you" + m.groupValues[1].let { if (it.isEmpty()) "" else " ($it)" } }
        SILENT.find(text)?.let { return "Phone went quiet for ${it.groupValues[1]}" }
        if (AlertKind.of(text) == AlertKind.OFF) return "Website filter off"
        return WORDS.replace(text, "Explicit words").trimEnd('.')
    }

    /**
     * Oldest first. NONE wherever this phone can't know: before it joined, after its last read, before the oldest line
     * of a full list, or while the other phone was silent all day.
     */
    private fun days(i: Input, alerts: List<Pair<Long, String>>, first: LocalDate, zone: ZoneId, offNow: Long?): List<Day> {
        val off = ArrayList<LongRange>(); val quiet = ArrayList<LongRange>()
        var offAt: Long? = null; var quietAt: Long? = null
        for ((t, text) in alerts) when {
            AlertKind.filterBack(text) -> { offAt?.let { off += it..t }; offAt = null }
            AlertKind.phoneBack(text) -> { quietAt?.let { quiet += it..t }; quietAt = null }
            AlertKind.of(text) == AlertKind.OFF -> offAt = offAt ?: t
            AlertKind.of(text) == AlertKind.SILENT -> quietAt = quietAt ?: t
        }
        // A one-off "filter turned off" line with no "running again" counts for its own day only.
        offAt?.let { off += it..(if (offNow != null) i.lastFetchMs.coerceAtLeast(it) else it) }
        if (!i.online && i.lastSeenMs > 0) quiet += i.lastSeenMs..Long.MAX_VALUE
        val from = maxOf(i.addedMs, if (alerts.size >= KEPT) alerts.first().first else 0L)
        return (0 until DAYS).map { n ->
            val d = first.plusDays(n.toLong())
            val start = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            when {
                end <= from || start > i.lastFetchMs -> Day.NONE
                off.any { it.first < end && it.last >= start } -> Day.OFF
                alerts.any { (t, text) -> t in start until end && AlertKind.of(text).needs } -> Day.LOOK
                quiet.any { it.first <= start && it.last >= minOf(end, i.lastFetchMs) } -> Day.NONE
                else -> Day.CLEAR
            }
        }
    }

    fun day(t: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

    /** Who to lead with: the first in [State] order, the newest news first among equals. */
    fun sorted(people: List<Person>): List<Person> =
        people.sortedWith(compareBy<Person> { it.state.ordinal }.thenByDescending { it.top?.t ?: 0L })

    fun parseAlerts(s: String): List<Pair<Long, String>> = s.lineSequence().mapNotNull { line ->
        val i = line.indexOf('\t')
        if (i <= 0) null else line.substring(0, i).toLongOrNull()?.let { it to line.substring(i + 1) }
    }.toList()

    /** The fixed replies that fit the moment; all of them are on the report page. */
    fun replies(s: State): List<Replies.Kind> = when (s) {
        State.CLEAR -> listOf(Replies.Kind.PROUD, Replies.Kind.CHEER)
        State.LOOK, State.OFF -> listOf(Replies.Kind.TALK, Replies.Kind.HERE)
        else -> emptyList()
    }
}
