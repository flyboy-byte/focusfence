package app.focusfence.dns

/**
 * The phone's pending alert lines, cut into the calls the server takes. The server keeps 20 lines per call, so a longer
 * backlog goes in several, oldest first, and the cursor only moves past what a call delivered. Sending just the newest
 * 20 and moving on lost the rest for good (plan 21, R9).
 */
object AlertBatch {
    data class Item(val seq: Long, val text: String, val important: Boolean)

    /** One call: its lines, which of them are housekeeping, and the cursor to save once the server accepted it. */
    data class Batch(val lines: List<String>, val minor: Set<Int>, val cursorAfter: Long)

    /** Signed payload includes line boundaries, delivery priority and the durable cursor. */
    fun payload(batch: Batch): String = buildString {
        append(batch.cursorAfter).append('|')
        append(batch.minor.sorted().joinToString(",")).append('|')
        for (line in batch.lines) append(line.length).append(':').append(line)
    }

    /** The server's per-call cap (`POST /v1/alerts`). */
    const val MAX_LINES = 20
    /** Calls per sync; the rest goes at the next pass, which is asked for at once. */
    const val MAX_BATCHES = 5

    /**
     * [items] in record order. A run of the same line becomes one "line (×N)", so a flapping state doesn't turn into
     * hundreds of notifications; different lines are never merged. The last batch's cursor is [scannedTo], past the
     * records after the last alert too. Empty when there is nothing to send.
     */
    fun plan(items: List<Item>, scannedTo: Long, maxLines: Int = MAX_LINES): List<Batch> {
        val runs = ArrayList<Pair<Item, Int>>()
        for (item in items) {
            val prev = runs.lastOrNull()
            if (prev != null && prev.first.text == item.text && prev.first.important == item.important) {
                runs[runs.lastIndex] = item to prev.second + 1
            } else runs += item to 1
        }
        val chunks = runs.chunked(maxLines)
        return chunks.mapIndexed { i, chunk ->
            Batch(
                lines = chunk.map { (item, n) -> if (n > 1) "${item.text} (×$n)" else item.text },
                minor = chunk.indices.filter { !chunk[it].first.important }.toSet(),
                cursorAfter = if (i == chunks.lastIndex) scannedTo else chunk.last().first.seq,
            )
        }
    }
}
