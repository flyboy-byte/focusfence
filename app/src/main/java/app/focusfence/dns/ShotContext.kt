package app.focusfence.dns

/**
 * What was on the front screen when a picture was scored, recorded so an export can show what flags that turn out
 * wrong have in common. Nothing here decides a flag. Pure, so it is tested on the JVM.
 */
object ShotContext {
    /** Body parts scoring under this aren't worth recording. */
    private const val PART_FROM = 0.10

    /** From AudioManager: modes 2 (phone call) and 3 (internet voice or video call), else whether sound is playing. */
    fun audio(mode: Int, mediaPlaying: Boolean): String? = when {
        mode == 2 || mode == 3 -> "call"
        mediaPlaying -> "media"
        else -> null
    }

    /**
     * A screen's short name from a window event's class ("VideoCallActivity"), or null for a bare widget (popups,
     * toasts), which says nothing about which screen is open. Class names are the app's code, never its content.
     */
    fun window(className: String?): String? {
        val c = className?.trim().orEmpty()
        if (c.isEmpty() || c.startsWith("android.widget.") || c.startsWith("android.view.")) return null
        return c.substringAfterLast('.').filter { it.isLetterOrDigit() || it == '_' || it == '$' }.take(60).ifEmpty { null }
    }

    /** "FACE_FEMALE=0.812,FEMALE_BREAST_COVERED=0.520": every part the body check scored at all, strongest first. */
    fun parts(body: Map<String, Double>?): String? = body.orEmpty().entries
        .filter { it.value >= PART_FROM }.sortedByDescending { it.value }
        .joinToString(",") { "${it.key}=${"%.3f".format(java.util.Locale.ROOT, it.value)}" }.ifEmpty { null }

    /** Whether [part]'s best score came from the whole "screen" or from a "part" of it checked on its own. */
    fun foundIn(part: String?, screen: Map<String, Double>?, parts: Map<String, Double>?): String? = when {
        part == null -> null
        (screen?.get(part) ?: 0.0) >= (parts?.get(part) ?: 0.0) -> "screen"
        else -> "part"
    }
}
