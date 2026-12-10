package app.focusfence.dns

/**
 * "Is screenshot capture actually working?" in one line, for the Monitoring
 * screen. Most captures are never shown to anyone, so without this the owner
 * can't tell a working pipeline from a silently blocked one. Pure, so every
 * branch is tested.
 *
 * Blockers are reported in the order a user would fix them; once nothing is
 * blocking, the last capture and its AI verdict are shown.
 */
object CaptureStatus {

    data class Inputs(
        val screenshotsOn: Boolean,
        val supported: Boolean,
        val accessibilityOn: Boolean,
        /** True in "all apps" mode; then [watchedApps] (chosen count) doesn't matter. */
        val watchAll: Boolean,
        val watchedApps: Int,
        val aiOn: Boolean,
        val lastShotAt: Long,
        val lastPkg: String?,
        val lastLabel: String?,
        val lastScore: Double?,
        val lastFlagged: Boolean,
        val taken: Long,
        val flagged: Long,
        val failed: Long,
        val aiLoadFailed: Boolean,
        val verifierFailed: Boolean = false,
        /** The app whose pictures lately came out blank ([BlankShot]), or null. */
        val blindApp: String? = null,
    )

    enum class Level { OFF, BLOCKED, WAITING, WORKING, WARNING }

    data class Status(val level: Level, val text: String)

    fun describe(i: Inputs, now: Long, ago: (Long) -> String): Status {
        if (!i.supported) return Status(Level.BLOCKED, "Screenshots need Android 11 or newer.")
        if (!i.screenshotsOn) return Status(Level.OFF, "Screenshots are off.")
        if (!i.accessibilityOn) return Status(Level.BLOCKED, "Not capturing: turn on Focus Fence's accessibility service (Settings → Accessibility).")
        if (!i.watchAll && i.watchedApps == 0) return Status(Level.BLOCKED, "Not capturing: choose at least one app to watch.")
        if (i.lastShotAt == 0L && i.failed > 0) {
            return Status(
                Level.WARNING,
                "Capture is trying but failing (${i.failed} attempts). Android may be refusing screenshots " +
                    "for the watched app (some apps block them), or the accessibility service needs restarting.",
            )
        }
        val blind = i.blindApp?.let { "$it blocks screenshots, so pictures there aren't checked." }
        if (i.lastShotAt == 0L && blind != null) return Status(Level.WORKING, blind)
        if (i.lastShotAt == 0L) {
            return Status(
                Level.WAITING,
                "Ready. Nothing captured yet — open a watched app and use it for a minute or two " +
                    "(the first capture comes after a random delay).",
            )
        }
        // Totals are shown as numbers beside this line, so it only says what happened last. The model's label is
        // named only when it flagged something: "hentai 11%" on an ordinary screen read as an accusation.
        val sb = StringBuilder("Last check ${ago(i.lastShotAt)}")
        if (i.lastPkg != null) sb.append(" in ").append(i.lastPkg)
        when {
            !i.aiOn -> sb.append(". Flagging explicit pictures is off.")
            i.aiLoadFailed -> sb.append(". The AI model failed to load, so it wasn't scored.")
            i.lastLabel == null -> sb.append(". Not scored.")
            i.lastFlagged -> sb.append(" was flagged: ${i.lastLabel} ${pct(i.lastScore)}.")
            else -> sb.append(". Nothing found.")
        }
        if (i.failed > 0) sb.append(" ${i.failed} couldn't be taken.")
        if (i.aiOn && i.verifierFailed) sb.append(" The second model failed to load, so partners aren't alerted to pictures.")
        if (blind != null) sb.append(" ").append(blind)
        val warn = (i.aiOn && (i.aiLoadFailed || i.verifierFailed)) || (i.failed > 0 && i.failed >= i.taken)
        return Status(if (warn) Level.WARNING else Level.WORKING, sb.toString())
    }

    /** The word check on its own line, so "nothing found" can't be mistaken for "not checking". Null when it is off. */
    fun words(on: Boolean, accessibilityOn: Boolean, lastAt: Long, lastApp: String?, ago: (Long) -> String): String? = when {
        !on -> null
        !accessibilityOn -> "Words: not being read (accessibility is off)."
        lastAt == 0L -> "Words: on, nothing read yet."
        else -> "Words: last read ${ago(lastAt)}" + (lastApp?.let { " in $it" } ?: "") + "."
    }

    /**
     * The model that confirms a picture before a partner is alerted. It runs only on a likely finding, so [failed] is
     * null until it has had a reason to. Null line when pictures aren't scored at all.
     */
    fun secondOpinion(shotsOn: Boolean, aiOn: Boolean, failed: Boolean?): String? = when {
        !shotsOn || !aiOn -> null
        failed == true -> "Second-opinion model: not running, so partners aren't alerted to pictures."
        failed == false -> "Second-opinion model: working."
        else -> "Second-opinion model: not needed yet."
    }

    private fun pct(score: Double?): String = if (score == null) "" else "${(score * 100).toInt()}%"
}
