package app.focusfence.sync

import app.focusfence.dns.Goals
import app.focusfence.dns.LogJson
import app.focusfence.dns.Replies
import app.focusfence.dns.ReportSeal
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * What the partner screen does beyond the alert feed (plan 29 A): reads someone's goals out of their sealed report with
 * this phone's copy of the key, and sends one of the fixed replies. Both block: call them off the main thread.
 */
object PartnerReads {
    /** From the newest summary. [checks]: what that phone checks ("filter", "shots", "words"), null from older apps. */
    class Report(val goals: List<Goals.Shared>, val checks: Set<String>?, val atMs: Long)

    private val cache = ConcurrentHashMap<String, Report>()
    private const val KEEP_MS = 10 * 60_000L

    fun cached(id: String): Report? = cache[id]

    /**
     * Only for a person's own page, opened by hand: the server notes it as "looked at your report", which is true there
     * and wouldn't be from a list or in the background.
     */
    fun report(s: SyncStore.Seen, now: Long): Report? {
        cache[s.id]?.let { if (now - it.atMs < KEEP_MS) return it }
        if (s.reportKey.isEmpty() || s.linkGone) return null
        val body = Api(s.server).get("/p/${s.token}/data").takeIf { it.code == 200 }?.body ?: return null
        val rows = body.optJSONArray("reports") ?: return null
        val newest = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.maxByOrNull { it.optLong("to") } ?: return null
        val plain = ReportSeal.open(s.reportKey, newest.optString("blob"), body.optString("deviceId")) ?: return null
        val m = LogJson.decode(plain.toString(Charsets.UTF_8)) ?: return null
        return Report(Goals.parseReport(m["goals"] as? String), (m["checks"] as? String)?.split(',')?.filter { it.isNotEmpty() }?.toSet(), now)
            .also { cache[s.id] = it }
    }

    /** Null when it went, else what to tell the person. A typed note stays on the report page, which seals it. */
    fun reply(s: SyncStore.Seen, kind: Replies.Kind, about: String, failed: String): String? = runCatching {
        val r = Api(s.server).post("/p/${s.token}/replies", JSONObject().put("kind", kind.key).put("about", about).put("note", ""))
        if (r.code == 200) null else r.body?.optString("error")?.takeIf { it.isNotEmpty() } ?: failed
    }.getOrElse { failed }
}
