package app.focusfence.dns

/**
 * The partner-facing summary of a stretch of the activity log: the partner report, sealed with the report key
 * ([ReportSeal], D-023) and opened on partners' devices. It is built on the phone, from the same records the phone
 * keeps, and only the summary leaves, never raw lines.
 *
 * Protection comes first on purpose: a quiet report means nothing if filtering
 * was off, so off-time, integrity changes and record gaps lead.
 *
 * Messages are flat [LogJson] objects. List-valued fields are encoded as lines
 * ("key\tcount" per line) so the one tiny codec covers both ends. Pure JVM.
 */
class Digest(private val fromT: Long, startsOff: Boolean = false) {

    private var lookups = 0L
    private var blocked = 0L
    private val blockedBy = LinkedHashMap<String, Long>()
    private val categories = LinkedHashMap<String, Long>()
    private val categoryHosts = HashMap<String, Long>()
    private val blockedHosts = HashMap<String, Long>()
    private val sites = HashMap<String, Long>()
    private val appMs = HashMap<String, Long>()
    private val appSince = HashMap<String, Long>()
    private val events = ArrayList<String>()
    private var enforcements = 0L
    private var flaggedShots = 0L
    private var firstSeq = -1L
    private var lastSeq = -1L
    private var missing = 0L
    private var offSince = if (startsOff) fromT else -1L
    /** Whether an off span has opened in this slice, so a recovery with no start of its own is counted only once. */
    private var offSeen = startsOff
    private var offMs = 0L
    /** Times the network went bad (degraded / upstream down): one count, not a line each. */
    private var networkTrouble = 0L
    private var lastT = fromT

    fun add(f: Map<String, Any?>) {
        val t = f["t"] as? Long ?: return
        if (t < fromT) return
        if (t > lastT) lastT = t
        (f["seq"] as? Long)?.let { seq ->
            if (firstSeq < 0) firstSeq = seq
            if (lastSeq >= 0 && seq > lastSeq + 1) missing += seq - lastSeq - 1
            if (seq > lastSeq) lastSeq = seq
        }
        when (f["type"]) {
            LogEvents.TYPE_DNS -> {
                lookups++
                val host = f["host"] as? String ?: return
                val cats = (f["cat"] as? String)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
                for (c in cats) categories.inc(c)
                if (cats.isNotEmpty()) categoryHosts.inc("$host [${cats.joinToString(",")}]")
                if (f["decision"] == "blocked") {
                    blocked++
                    blockedBy.inc(f["reason"] as? String ?: "?")
                    blockedHosts.inc(host)
                }
            }
            LogEvents.TYPE_URL -> (f["host"] as? String)?.let { host ->
                sites.inc(host)
                // Address-bar hosts matching a bundle count like DNS category hits.
                val cats = (f["cat"] as? String)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
                for (c in cats) categories.inc(c)
                if (cats.isNotEmpty()) categoryHosts.inc("$host [${cats.joinToString(",")}] (browser)")
            }
            LogEvents.TYPE_TEXT -> {
                // Sites named on screen that match a bundle: shown, not necessarily visited.
                val hits = (f["hits"] as? String).orEmpty()
                for (h in hits.split(';').filter { it.isNotBlank() }) {
                    val host = h.substringBefore(':')
                    val cats = h.substringAfter(':', "").split(',').filter { it.isNotBlank() }
                    for (c in cats) categories.inc(c)
                    categoryHosts.inc("$host [${cats.joinToString(",")}] (on screen)")
                }
                // Risky words: counted per category, shown as the words themselves.
                for (part in (f["terms"] as? String).orEmpty().split(';').filter { it.isNotBlank() }) {
                    val cat = part.substringBefore(':')
                    categories.inc(cat)
                    categoryHosts.inc("\"${part.substringAfter(':')}\" [$cat] (words on screen)")
                }
            }
            LogEvents.TYPE_APP -> {
                val pkg = f["pkg"] as? String ?: return
                if (f["state"] == "fg") {
                    appSince[pkg] = t
                } else {
                    appSince.remove(pkg)?.let { start ->
                        // Cap one span at 4 h: a missed "bg" must not invent a day of use.
                        appMs[pkg] = (appMs[pkg] ?: 0L) + (t - start).coerceIn(0L, 4 * 3_600_000L)
                    }
                }
            }
            LogEvents.TYPE_ENFORCE -> enforcements++
            // Continued captures are diagnostic evidence for the incident that was already counted.
            LogEvents.TYPE_SHOT -> if (f["flagged"] == true && f["same_scene"] != true) flaggedShots++
            LogEvents.TYPE_SERVICE -> {
                if (f["comp"] == "vpn") {
                    when (f["state"]) {
                        "start" -> if (offSince >= 0) {
                            offMs += t - offSince
                            offSince = -1
                        }
                        "stop" -> if (f["detail"] != "restart") offFrom(t)
                        "revoked", "destroyed", "establish_failed", "reader_exit" -> offFrom(t)
                    }
                }
                if (f["comp"] == "vpn" && f["state"] == "health" && healthNow(f) in NETWORK_HEALTH) {
                    networkTrouble++
                } else {
                    alertText(f)?.let { events += it }
                }
            }
            LogEvents.TYPE_INTEGRITY -> {
                // A killed app writes no stop record: the integrity trail is then the only trace of the gap.
                if (f["key"] == "vpn") {
                    if (f["value"] == "stopped") offFrom(t)
                    else if (f["value"] == "running") {
                        if (offSince >= 0) { offMs += t - offSince; offSince = -1 }
                        else if (f["was"] == "stopped" && !offSeen) { offMs += t - fromT; offSeen = true }
                    }
                }
                alertText(f)?.let { events += it }
            }
        }
    }

    private fun offFrom(t: Long) {
        if (offSince < 0) { offSince = t; offSeen = true }
    }

    /** The digest message covering [fromT]..[toT]. */
    fun build(toT: Long): Map<String, Any?> {
        val stillOff = if (offSince >= 0) toT - offSince else 0L
        return linkedMapOf(
            "kind" to KIND_DIGEST,
            "v" to 1,
            "from" to fromT,
            "to" to toT,
            "off_min" to (offMs + stillOff) / 60_000,
            "missing" to missing,
            "net_trouble" to networkTrouble,
            "seq_first" to firstSeq,
            "seq_last" to lastSeq,
            "events" to events.takeLast(MAX_EVENTS).joinToString("\n"),
            "lookups" to lookups,
            "blocked" to blocked,
            "blocked_by" to pairs(blockedBy.entries.map { it.key to it.value }),
            "cats" to pairs(categories.entries.map { it.key to it.value }),
            "cat_hosts" to pairs(top(categoryHosts, TOP)),
            "top_blocked" to pairs(top(blockedHosts, TOP)),
            "sites" to pairs(top(sites, TOP)),
            "apps_min" to pairs(top(appMs, TOP).map { it.first to it.second / 60_000 }.filter { it.second > 0 }),
            "enforce" to enforcements,
            "flagged_shots" to flaggedShots,
        )
    }

    private fun MutableMap<String, Long>.inc(k: String) {
        this[k] = (this[k] ?: 0L) + 1
    }

    companion object {
        const val KIND_DIGEST = "digest"
        private const val TOP = 15
        private const val MAX_EVENTS = 50

        /**
         * Whether [f] (already given [alertText]) is worth an instant email/notification, not just a line in the report.
         * Routine things stay report-only (2026-11-24, the maintainer: partners were mailed on every app update and whenever
         * mobile DNS got flaky): an update to a newer version, and network-quality health states. A downgrade, and
         * the health states that mean the filter is bypassed or not seeing traffic, still go out at once.
         */
        fun isUrgent(f: Map<String, Any?>): Boolean {
            if (f["type"] != LogEvents.TYPE_SERVICE) return true
            val comp = f["comp"]; val state = f["state"]
            if (comp == "app" && state == "updated") {
                val d = f["detail"] as? String ?: return true
                val from = d.substringAfter("from=", "").substringBefore(',')
                val to = d.substringAfter("to=", "").substringBefore(',')
                return compareVersions(to, from) < 0 // only a downgrade is urgent
            }
            if (comp == "vpn" && state == "health") {
                val now = (f["detail"] as? String)?.substringBefore(',')
                return now !in NETWORK_HEALTH
            }
            // Report-only for its first week (2026-11-25): in the report, never an instant alert.
            if (comp == "partner" && state == "shot_shared") return false
            // Plan 23: a new or harder goal waits for the report; removing, easing or rewording one goes out at once.
            if (comp == "goal") return Goals.isUrgent(state as? String ?: "")
            // Plan 30: a pause's start and end are the report's business; only a risky site that opened is an alert.
            if (comp == "pause") return state == "opened" || state == "looked_up"
            if (comp == "monitor" && (state == "suggestive" || state == "uncertain" || state == "body_unavailable" || state == "verifier_unavailable" || state == "blind")) return false
            // A longer strict wait is routine (report only); a shorter one goes out at once.
            if (comp == "strict" && state == "wait_longer") return false
            // Plan 33: leaving for another user goes out at once; coming back is a report line.
            if (comp == UserSwitch.COMP) return state == UserSwitch.AWAY
            // D-057: removing a block rule is the report's business, never an instant alert.
            if (comp == "block" && (state == "rule_removed" || state == "app_unblocked")) return false
            // Stricter is routine; less strict goes out at once.
            if (comp == "monitor" && state == "sensitivity") return Sensitivity.loosened(f["detail"] as? String)
            return true
        }

        /** The alert text if [f] should be sent right away, else null. */
        fun urgentText(f: Map<String, Any?>): String? = alertText(f)?.takeIf { isUrgent(f) }

        private val NETWORK_HEALTH = setOf("degraded", "upstream_down")

        /** Plain names for integrity keys partners read most (journey 5); others keep "key changed: a → b". */
        private val INTEGRITY_WORDS = mapOf(
            "a11y_bound" to "Screen-check service",
            "a11y_enabled" to "Screen-check accessibility setting",
            "usage_access" to "Usage access",
            "admin_active" to "Uninstall protection",
            "battery_exempt" to "Battery exemption",
            "capture_screenshots" to "Screen checks",
            "capture_ai" to "Screen-check AI",
            "capture_verifier" to "Picture double-check",
            "capture_text" to "On-screen text capture",
            "capture_scope" to "Apps screen checks watch",
            "list_adult" to "Adult sites list",
            "list_bypass" to "Ways-around-the-filter list",
        )

        private fun word(v: String?): String = when (v) {
            "true" -> "on"; "false" -> "off"; "block" -> "Block"; "report" -> "Report"; "off" -> "Off"; null -> "?"; else -> v
        }

        private fun healthNow(f: Map<String, Any?>): String = (f["detail"] as? String).orEmpty().substringBefore(',')

        /** Compares "2.11.0-accountable"-style versions by their numeric parts; unparseable counts as equal. */
        fun compareVersions(a: String, b: String): Int {
            val x = a.substringBefore('-').split('.').map { it.toIntOrNull() ?: return 0 }
            val y = b.substringBefore('-').split('.').map { it.toIntOrNull() ?: return 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return 0
        }

        /**
         * Human text for a record a partner should know about, or null. It decides the report's "events"; instant
         * alerts are the subset [isUrgent] passes ([urgentText]).
         */
        fun alertText(f: Map<String, Any?>): String? {
            val type = f["type"]
            if (type == LogEvents.TYPE_INTEGRITY) {
                val key = f["key"] as? String ?: return null
                val was = f["was"] as? String ?: return null // first observation, not a change
                // Billing hint, not protection: it flips true -> no_vpn -> true for a second on every app
                // update (the tunnel is down while the package is replaced) and mailed partners "Filter
                // turned off" for a routine update. Real outages are still the vpn svc records above.
                if (key == "vpn_metered") return null
                // Whether alerts may be delayed, not whether protection changed: the phone warns its owner instead.
                if (key == "data_saver") return null
                if (key == "vpn") when (f["value"]) {
                    "stopped" -> return FILTER_STOPPED
                    "running" -> return FILTER_RUNNING
                }
                INTEGRITY_WORDS[key]?.let { name -> return "$name: ${word(was)} → ${word(f["value"] as? String)}" }
                return "$key changed: $was → ${f["value"]}"
            }
            if (type != LogEvents.TYPE_SERVICE) return null
            val comp = f["comp"]
            val state = f["state"] as? String ?: return null
            return when {
                comp == "vpn" && state == "stop" -> if (f["detail"] == "restart") null else "Filter turned off"
                comp == "vpn" && state == "revoked" -> "Filter VPN revoked or replaced by another VPN"
                comp == "vpn" && state == "establish_failed" -> "Filter failed to start"
                comp == "vpn" && state == "still_off" -> {
                    val min = (f["detail"] as? String).orEmpty().substringAfter("min=", "").substringBefore(',').toLongOrNull()
                    FILTER_STILL_OFF + when {
                        min == null -> ""
                        min < 60 -> " after $min min"
                        else -> " after ${min / 60} h"
                    }
                }
                comp == "vpn" && state == "health" -> {
                    val d = f["detail"] as? String ?: return null
                    val now = d.substringBefore(',')
                    if (now in PROBLEM_HEALTH) "Filter problem: $now" else null
                }
                comp == "admin" && state == "admin_disable_requested" -> "Uninstall protection is being turned off. Focus Fence may be uninstalled next"
                comp == "admin" && state.startsWith("admin_disable") -> "Uninstall protection turned off"
                comp == "admin" && state == "admin_enabled" -> "Uninstall protection turned on"
                comp == "admin" && state == "legacy_cleared" -> null // housekeeping after D-028, not a change
                comp == "admin" -> "Managed mode: $state" + detail(f)
                comp == "block" && state == "rule_removed" -> "Removed a block rule"
                comp == "block" && state == "app_unblocked" -> "Stopped blocking an app"
                comp == "block" && state == "partner_alerts_off" -> "Turned off partner alerts for repeated blocked tries"
                comp == "block" && state == "partner_alerts_on" -> "Turned partner alerts for repeated blocked tries back on"
                comp == "monitor" && state == "text" ->
                    WORDS_ALERT + ((f["detail"] as? String)?.takeIf { it.isNotBlank() }?.let { " in $it" } ?: "")
                comp == "monitor" && state == "sensitivity" -> {
                    val to = Sensitivity.fromName((f["detail"] as? String).orEmpty().substringAfter("to=", "").substringBefore(','))
                    "Screen check sensitivity set to " + to.name.lowercase().replaceFirstChar { it.uppercase() } +
                        if (Sensitivity.loosened(f["detail"] as? String)) " (less strict)" else ""
                }
                comp == "monitor" && state == "suggestive" ->
                    "Possibly suggestive picture (covered body parts)" + ((f["detail"] as? String)?.takeIf { it.isNotBlank() }?.let { " in $it" } ?: "")
                comp == "monitor" && state == "uncertain" ->
                    "A picture the checks weren't sure about" + ((f["detail"] as? String)?.takeIf { it.isNotBlank() }?.let { " in $it" } ?: "")
                comp == "monitor" && state == "verifier_unavailable" ->
                    "A flagged picture couldn't be double-checked, so partners weren't alerted" + ((f["detail"] as? String)?.takeIf { it.isNotBlank() }?.let { " (in $it)" } ?: "")
                comp == "monitor" && state == "body_unavailable" ->
                    "A risky screen couldn't be checked for nudity" + ((f["detail"] as? String)?.takeIf { it.isNotBlank() }?.let { " in $it" } ?: "")
                comp == "monitor" && state == "blind" ->
                    "Screen checks couldn't see " + ((f["detail"] as? String)?.takeIf { it.isNotBlank() } ?: "an app") + ", which blocks screenshots"
                comp == "monitor" && state == "blind_browser" ->
                    ((f["detail"] as? String)?.takeIf { it.isNotBlank() } ?: "A browser") +
                        " blocked screenshots (usually a private tab), so pictures there weren't checked"
                comp == "monitor" && state == "bypass_app" ->
                    "Opened " + ((f["detail"] as? String)?.takeIf { it.isNotBlank() } ?: "an app") + ", which gets around the website filter"
                comp == UserSwitch.COMP && state == UserSwitch.AWAY -> UserSwitch.AWAY_LINE
                comp == UserSwitch.COMP && state == UserSwitch.BACK -> UserSwitch.backLine(f["detail"] as? String)
                // Plan 28: the first thing a new phone says, so partners know what protects it.
                comp == "partner" && state == "moved_in" -> (f["detail"] as? String).orEmpty().let { PhoneMove.arrivedLine("filter=on" in it, "checks=on" in it) }
                comp == "partner" && state == "shot_expired" -> "A queued screenshot never reached the server"
                comp == "goal" -> Goals.alertText(state, f["detail"] as? String)
                comp == "pause" && (state == "opened" || state == "looked_up") ->
                    Pause.openedLine(((f["detail"] as? String).orEmpty()).substringAfter("cat=", "").substringBefore(','), state)
                comp == "pause" && state == "ended" -> (f["detail"] as? String).orEmpty().let { d ->
                    Pause.endedLine(d.substringAfter("min=", "").substringBefore(',').toIntOrNull() ?: 1, d.substringAfter("flagged=", "").substringBefore(',').toIntOrNull() ?: 0,
                        d.substringAfter("unconfirmed=", "").substringBefore(',').toIntOrNull() ?: 0)
                }
                comp == "block" && state == "repeated" -> {
                    val d = (f["detail"] as? String).orEmpty()
                    val cat = d.substringAfter("cat=", "").substringBefore(',')
                    val n = d.substringAfter("n=", "").substringBefore(',')
                    "$BLOCKED_ALERT ${Categories.bundle(cat)?.label ?: cat} sites $n times in 10 minutes"
                }
                comp == "strict" -> when (state) {
                    "unlock_requested" -> "Strict mode: unlock requested" + detail(f)
                    "unlock_open" -> "Strict mode: unlock window opened after the wait"
                    "unlocked" -> "Strict mode: unlocked with a code" + detail(f)
                    "partner_override", "own_pin_override" -> "Strict mode: a protected setting was changed with a code" + detail(f)
                    // Plan 12 §3: asked, approved and denied are told by the server as they happen; this is the change itself.
                    "partner_approval_used" -> "Strict mode: changed with a partner's OK: " +
                        ((f["detail"] as? String)?.let { d -> GuardPolicy.Action.values().firstOrNull { it.name.equals(d, true) }?.let(UnlockAsk::what) } ?: "a protected setting")
                    "wait_longer" -> StrictWait.longerLine((f["detail"] as? String).orEmpty().substringAfter("min=", "").substringBefore(',').toIntOrNull() ?: StrictWait.DEFAULT)
                    "wait_shorter" -> (f["detail"] as? String).orEmpty().let { d ->
                        StrictWait.shorterLine(d.substringAfter("from=", "").substringBefore(',').toIntOrNull() ?: StrictWait.DEFAULT,
                            d.substringAfter("to=", "").substringBefore(',').toIntOrNull() ?: StrictWait.DEFAULT)
                    }
                    "disabled" -> "Strict mode turned off"
                    "enabled" -> "Strict mode turned on"
                    else -> null // "relocked": the owner cancelled their own request
                }
                comp == "app" && state == "updated" -> "App updated" + detail(f)
                comp == "log" && state == "cleared" -> "Activity log cleared on the phone. What you were sent before is kept"
                comp == "log" && state == "setting" -> "Recording setting changed" + detail(f)
                comp == "partner" && state == "partner_removed" -> "A partner was removed" + detail(f)
                // Plan 13: who can read the report is never a silent change for the others watching.
                comp == "partner" && state == "partner_joined" -> "A new partner joined" + detail(f)
                comp == "partner" && state == "device_added" -> "A partner added a device" + detail(f)
                comp == "partner" && state == "server_left" ->
                    "This phone is leaving the server" + detail(f) + ". Partners here won't hear from it after this."
                comp == "partner" && state == "shot_auto_sent" ->
                    SHOT_ALERT + detail(f) + ". Open the report to see it."
                comp == "partner" && state == "shot_shared" ->
                    "A screenshot was queued for sharing" + detail(f)
                comp == "partner" && state == "shot_manual_sent" ->
                    "Shared a blurred screenshot with you" + detail(f) + ". Open the report to see it."
                else -> null
            }
        }

        /** The server's report page reads these back to say whether the filter is off (plan 19). */
        const val FILTER_STOPPED = "Website filter stopped"
        const val FILTER_RUNNING = "Website filter running again"
        const val FILTER_STILL_OFF = "Website filter is still off"

        /** Lines that say the filter is off, in this and in older apps' words (their change line was unworded). */
        private val FILTER_OFF_LINES = listOf(FILTER_STOPPED, FILTER_STILL_OFF, PhoneMove.ARRIVED_OFF, "vpn changed: running → stopped")
        private val FILTER_ON_LINES = listOf(FILTER_RUNNING, PhoneMove.ARRIVED_ON, PhoneMove.MOVED, "vpn changed: stopped → running")

        /**
         * When partners were first told the filter is off, or null if the latest word is that it runs. Only the
         * lines from the integrity trail and the keeper count: it writes a "running" for every "stopped", so a quick
         * off and on can't leave this stuck off.
         */
        fun filterOffSince(alerts: List<Pair<Long, String>>): Long? {
            var since: Long? = null
            for ((t, text) in alerts.sortedBy { it.first }) {
                if (FILTER_ON_LINES.any { text.startsWith(it) }) since = null
                else if (since == null && FILTER_OFF_LINES.any { text.startsWith(it) }) since = t
            }
            return since
        }

        private const val SHOT_ALERT = "A screenshot was flagged and sent to you blurred"
        private const val WORDS_ALERT = "Explicit words on screen"
        private const val BLOCKED_ALERT = "Tried to open blocked"

        /** Whether an alert line is of a kind that comes several at a time ([AlertGroup]). Judged on its own wording. */
        fun arrivesInRuns(line: String): Boolean =
            listOf(SHOT_ALERT, WORDS_ALERT, BLOCKED_ALERT).any { line.startsWith(it) }

        private val PROBLEM_HEALTH = setOf("degraded", "upstream_down", "silent", "bypassed", "lockdown")

        private fun detail(f: Map<String, Any?>): String =
            (f["detail"] as? String)?.takeIf { it.isNotBlank() && it != "user" }?.let { " ($it)" } ?: ""

        fun pairs(items: List<Pair<String, Long>>): String =
            items.joinToString("\n") { "${it.first.replace('\t', ' ').replace('\n', ' ')}\t${it.second}" }

        fun parsePairs(s: String?): List<Pair<String, Long>> =
            s.orEmpty().lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
                val i = line.lastIndexOf('\t')
                if (i < 0) null else line.substring(0, i) to (line.substring(i + 1).toLongOrNull() ?: return@mapNotNull null)
            }.toList()

        private fun top(m: Map<String, Long>, n: Int): List<Pair<String, Long>> =
            m.entries.sortedByDescending { it.value }.take(n).map { it.key to it.value }
    }
}
