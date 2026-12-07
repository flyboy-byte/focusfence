package app.focusfence.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Partners' replies (plan 22 step 3), as they reach this phone at check-in: the reply line ("Sam: Proud of you"),
 * what it answers, and the note, opened here with the report key. Only this phone ever has the note in clear, so it
 * stays in its own prefs file and is never logged or sent on.
 */
object ReplyStore {
    private const val PREFS = "focusfence_replies"
    private const val KEY = "replies"
    private const val KEEP = 50

    data class Reply(val t: Long, val text: String, val about: String, val note: String?, val noteLost: Boolean)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Reply> = runCatching {
        val a = JSONArray(prefs(ctx).getString(KEY, "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            Reply(it.optLong("t"), it.optString("text"), it.optString("about"),
                it.optString("note").takeIf { n -> n.isNotEmpty() }, it.optBoolean("lost"))
        }
    }.getOrDefault(emptyList()).sortedByDescending { it.t }

    fun add(ctx: Context, r: Reply) {
        val list = (listOf(r) + all(ctx)).distinctBy { it.t to it.text }.take(KEEP)
        val a = JSONArray()
        list.forEach { x ->
            a.put(JSONObject().put("t", x.t).put("text", x.text).put("about", x.about).put("note", x.note ?: "").put("lost", x.noteLost))
        }
        prefs(ctx).edit().putString(KEY, a.toString()).apply()
    }

    /** The newest cheer or reply about goal [id] in the last week, for its card. */
    fun latestFor(ctx: Context, about: String, now: Long): Reply? =
        all(ctx).firstOrNull { it.about == about && now - it.t < 7 * 86_400_000L }

    fun clear(ctx: Context) { prefs(ctx).edit().remove(KEY).apply() }
}
