package app.focusfence.dns

/**
 * Where a queued screenshot is now, for the review card (plan 21, R4). "On the server" is the furthest this can know:
 * it never claims a partner has seen anything.
 */
object ShareState {
    enum class State { NOTE_WINDOW, WAITING, FAILED, SENDING, ON_SERVER, EXPIRED, UNKNOWN }

    /** A picture still not on the server after this long is given up: the report keeps nine days. */
    const val EXPIRE_MS = 7L * 24 * 3_600_000

    fun expired(queuedMs: Long, now: Long): Boolean = queuedMs > 0 && now - queuedMs > EXPIRE_MS

    /** [fileState]: "json" (queued), "sending" (claimed for upload) or null (no file). */
    fun of(fileState: String?, sendAt: Long, sentMs: Long?, now: Long, failedMs: Long? = null, expiredMs: Long? = null): State = when {
        sentMs != null -> State.ON_SERVER
        expiredMs != null -> State.EXPIRED
        fileState == "sending" -> State.SENDING
        fileState == "json" -> if (sendAt > now) State.NOTE_WINDOW else if (failedMs != null) State.FAILED else State.WAITING
        else -> State.UNKNOWN
    }
}
