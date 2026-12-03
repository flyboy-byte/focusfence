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

    /**
     * A server that numbers its rows (plan 21): the number decides, so a line stamped with an already read time, or
     * after the server's clock stepped back, still arrives. [afterSeq] 0 means no number read yet: [afterT] decides
     * once more. Rows without numbers mean an older server, and the time rule stands. [lastSeq] is the newest number the
     * server has given (0 if it doesn't say). The returned cursor is a number, 0 for none.
     */
    fun <T> readSeq(rows: List<T>, afterSeq: Long, afterT: Long, lastSeq: Long, seq: (T) -> Long, time: (T) -> Long): Read<T> {
        if (rows.isNotEmpty() && rows.none { seq(it) > 0 }) return Read(read(rows, afterT, time).rows, 0)
        val fresh = rows.filter { if (afterSeq > 0) seq(it) > afterSeq else time(it) > afterT }
        return Read(fresh, maxOf(afterSeq, lastSeq, rows.maxOfOrNull(seq) ?: 0))
    }

    /** Whether lines this phone never read were dropped by the server: its oldest is past the next one expected. */
    fun gap(afterSeq: Long, oldestSeq: Long): Boolean = afterSeq > 0 && oldestSeq > afterSeq + 1
}
