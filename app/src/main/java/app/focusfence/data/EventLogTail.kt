package app.focusfence.data

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Reads only the field at each line's start. A long record or a partial tail need not be decoded. */
internal object EventLogTail {
    private val sequence = Regex("^\\{\"seq\":(\\d+),")

    fun newestSequence(file: File): Long? = try {
        RandomAccessFile(file, "r").use { log ->
            val size = log.length()
            val chunk = ByteArray(8192)
            // {"seq": + up to 19 digits + the comma. Reserve a number only after its delimiter was written.
            val prefix = ByteArray(27)
            fun sequenceAt(start: Long): Long? {
                val length = minOf(size - start, prefix.size.toLong()).toInt()
                if (length <= 0) return null
                log.seek(start)
                log.readFully(prefix, 0, length)
                return sequence.find(String(prefix, 0, length, Charsets.US_ASCII))?.groupValues?.get(1)?.toLongOrNull()
            }

            var end = size
            while (end > 0) {
                val length = minOf(end, chunk.size.toLong()).toInt()
                val start = end - length
                log.seek(start)
                log.readFully(chunk, 0, length)
                for (i in length - 1 downTo 0) {
                    if (chunk[i] == '\n'.code.toByte()) sequenceAt(start + i + 1)?.let { return it }
                }
                end = start
            }
            sequenceAt(0)
        }
    } catch (e: IOException) {
        null
    }
}
