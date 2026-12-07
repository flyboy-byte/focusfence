package app.focusfence.dns

/**
 * An app that blocks screenshots (private browser tabs, banking apps) doesn't make Android refuse a screenshot of the
 * screen: the picture arrives with that window left blank, and scoring it would count a screen nobody saw as checked.
 * It is told apart from a plain black or white screen by the screen reader: words are on screen where the picture
 * shows one flat colour.
 */
object BlankShot {
    /** The part of the screen looked at: under the status bar and above where a keyboard would be. */
    const val TOP = 0.10
    const val BOTTOM = 0.55
    /** This many pieces of text must be inside that part, so an empty or loading screen doesn't count. */
    const val MIN_TEXT = 3
    private const val SPREAD = 4
    private const val SHARE = 0.998

    /** [luma] samples (0..255) from the part above; true when practically all are one shade. */
    fun flat(luma: IntArray): Boolean {
        if (luma.isEmpty()) return false
        val mid = luma.sortedArray()[luma.size / 2]
        return luma.count { it in mid - SPREAD..mid + SPREAD } >= luma.size * SHARE
    }

    /** Two blank pictures of an app in a row, so one caught mid page change says nothing. */
    class Streak {
        private var pkg: String? = null
        private var n = 0

        fun confirmed(app: String, blank: Boolean): Boolean {
            if (app != pkg) { pkg = app; n = 0 }
            n = if (blank) n + 1 else 0
            return n >= 2
        }
    }
}
