package app.focusfence.dns

/**
 * Where a queued screenshot is now, for the review card (plan 21, R4). "On the server" is the furthest this can know:
 * it never claims a partner has seen anything.
 */
object ShareState {
    enum class State { NOTE_WINDOW, WAITING, SENDING, ON_SERVER, UNKNOWN }

    /** [fileState]: "json" (queued), "sending" (claimed for upload) or null (no file). */
    fun of(fileState: String?, sendAt: Long, sentMs: Long?, now: Long): State = when {
        sentMs != null -> State.ON_SERVER
        fileState == "sending" -> State.SENDING
        fileState == "json" -> if (sendAt > now) State.NOTE_WINDOW else State.WAITING
        else -> State.UNKNOWN
    }
}
