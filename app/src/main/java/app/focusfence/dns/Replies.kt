package app.focusfence.dns

/**
 * Plan 22 step 3 and plan 23: a partner answers what they see on the report, an alert or a goal, with one of a few fixed
 * replies and, if they like, a short note. Compiled by app and server.
 *
 * The fixed reply and the partner's name are server-readable (the server words the owner's notice from them); the note
 * is sealed in the partner's browser with the report key ([ReportSeal.sealReply]), so only the owner's phone opens it.
 */
object Replies {
    enum class Kind(val key: String, val label: String) {
        PROUD("proud", "Proud of you"),
        TALK("talk", "Let's talk tonight"),
        CALL("call", "Call me when you can"),
        HERE("here", "I'm here for you"),
        CHEER("cheer", "Cheering you on");

        companion object {
            fun fromKey(k: String?): Kind? = values().firstOrNull { it.key == k }
        }
    }

    /** The owner-notice kind replies travel as (the server's `AlertEntry.kind`). */
    const val NOTICE_KIND = "reply"
    /** Characters of note a partner may type; the sealed form is base64url of iv + text + tag. */
    const val NOTE_MAX = 500
    const val SEALED_MAX = 4 * (12 + NOTE_MAX * 4 + 16) / 3 + 4
    /** Replies one partner may send a day: plenty for real use, a stop for a stuck script. */
    const val PER_DAY = 30

    private val ABOUT = Regex("^(alert:\\d{1,15}|goal:[A-Za-z0-9-]{1,16})?$")
    private val SEALED = Regex("^[A-Za-z0-9_-]*$")

    /** What a reply is about: `alert:<time>` (a line on the report), `goal:<id>`, or empty (the report as a whole). */
    fun aboutOk(about: String) = ABOUT.matches(about)

    fun sealedOk(note: String) = note.length <= SEALED_MAX && SEALED.matches(note)

    /** The owner's notice line, as the server words it: "Sam: Proud of you". */
    fun line(by: String, kind: Kind): String = "${by.ifBlank { "A partner" }}: ${kind.label}"

    /** The goal id in [about], if it's about a goal. */
    fun goalId(about: String): String? = about.removePrefix("goal:").takeIf { about.startsWith("goal:") && it.isNotEmpty() }

    /** The alert time in [about], if it's about an alert line. */
    fun alertT(about: String): Long? = about.removePrefix("alert:").takeIf { about.startsWith("alert:") }?.toLongOrNull()
}
