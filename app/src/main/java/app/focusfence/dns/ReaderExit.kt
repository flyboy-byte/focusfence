package app.focusfence.dns

/**
 * What it means that the tunnel reader's loop ended. A reader that stops by itself while the filter is meant to be
 * running leaves no DNS answered, and nothing else would notice: the service still says it runs (plan 21, R13).
 */
object ReaderExit {
    enum class Action { IGNORE, FAILED }

    /** [gen] is the reader's own start number, [current] the service's; [running] as the loop ended. */
    fun decide(gen: Int, current: Int, running: Boolean): Action =
        // A stop clears running before it closes the tunnel, and a restart gives the new reader a new number.
        if (gen == current && running) Action.FAILED else Action.IGNORE
}
