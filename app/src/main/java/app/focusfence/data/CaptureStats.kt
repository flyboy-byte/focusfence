package app.focusfence.data

import android.content.Context

/**
 * What the Monitoring screen needs to say whether capture works: the last
 * screenshot and running totals. Its own prefs file, so a write per capture
 * never wakes the `focusfence` rule listeners.
 */
object CaptureStats {
    private const val FILE = "focusfence_capture"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun recordShot(c: Context, t: Long, pkg: String, label: String?, score: Double?, flagged: Boolean) {
        val p = prefs(c)
        p.edit()
            .putLong("last_t", t)
            .putString("last_pkg", pkg)
            .putString("last_label", label)
            .putString("last_score", score?.toString())
            .putBoolean("last_flagged", flagged)
            .putLong("taken", p.getLong("taken", 0) + 1)
            .putLong("flagged", p.getLong("flagged", 0) + if (flagged) 1 else 0)
            .apply()
    }

    /** [pkg]'s pictures came out blank: it blocks screenshots. */
    fun recordBlind(c: Context, t: Long, pkg: String) {
        prefs(c).edit().putLong("blind_t", t).putString("blind_pkg", pkg).apply()
    }

    /** The app that blocked screenshots in the last day, or null. */
    fun blindPkg(c: Context, now: Long): String? =
        prefs(c).let { p -> p.getString("blind_pkg", null)?.takeIf { now - p.getLong("blind_t", 0) < 24 * 3_600_000L } }

    /** When screen text was last read, and where: no words are kept. */
    fun recordText(c: Context, t: Long, pkg: String) {
        prefs(c).edit().putLong("text_t", t).putString("text_pkg", pkg).apply()
    }

    fun lastText(c: Context): Pair<Long, String?> = prefs(c).let { it.getLong("text_t", 0L) to it.getString("text_pkg", null) }

    fun recordFailure(c: Context) {
        val p = prefs(c)
        p.edit().putLong("failed", p.getLong("failed", 0) + 1).apply()
    }

    fun setAiLoadFailed(c: Context, failed: Boolean) {
        prefs(c).edit().putBoolean("ai_load_failed", failed).apply()
    }

    fun setVerifierFailed(c: Context, failed: Boolean) {
        prefs(c).edit().putBoolean("verifier_failed", failed).apply()
    }

    /** Null until the second model has been tried. */
    fun verifierFailed(c: Context): Boolean? =
        prefs(c).let { if (it.contains("verifier_failed")) it.getBoolean("verifier_failed", false) else null }

    data class Snapshot(
        val lastAt: Long, val lastPkg: String?, val lastLabel: String?, val lastScore: Double?,
        val lastFlagged: Boolean, val taken: Long, val flagged: Long, val failed: Long, val aiLoadFailed: Boolean,
    )

    fun snapshot(c: Context): Snapshot {
        val p = prefs(c)
        return Snapshot(
            p.getLong("last_t", 0), p.getString("last_pkg", null), p.getString("last_label", null),
            p.getString("last_score", null)?.toDoubleOrNull(), p.getBoolean("last_flagged", false),
            p.getLong("taken", 0), p.getLong("flagged", 0), p.getLong("failed", 0), p.getBoolean("ai_load_failed", false),
        )
    }
}
