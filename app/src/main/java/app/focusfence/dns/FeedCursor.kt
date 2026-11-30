package app.focusfence.dns

/**
 * Where a partner's phone is in the server's alert feed. The server stamps every line sent in one call with the same
 * time, so "new" is judged against the cursor the read started from. A cursor moved on row by row hid every line after
 * the first, and the next read, asking only for newer ones, never got them back.
 */
object FeedCursor {
    /** The [rows] to handle now, in feed order, and the cursor to save once they are. */
    class Read<T>(val rows: List<T>, val cursor: Long)

    fun <T> read(rows: List<T>, after: Long, time: (T) -> Long): Read<T> {
        val fresh = rows.filter { time(it) > after }
        return Read(fresh, fresh.maxOfOrNull(time) ?: after)
    }
}
