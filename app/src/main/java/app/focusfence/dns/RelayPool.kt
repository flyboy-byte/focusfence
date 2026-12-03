package app.focusfence.dns

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionHandler
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * The relay's threads with a bounded waiting line (plan 21, R14). When it is full the longest-waiting lookup is
 * dropped: its app has the best chance of having given up, and DNS clients retry. Submitting never blocks, because the
 * caller is the tunnel reader.
 */
object RelayPool {
    const val THREADS = 12
    const val MAX_WAITING = 256

    fun create(threads: Int = THREADS, maxWaiting: Int = MAX_WAITING, onDrop: () -> Unit): ThreadPoolExecutor {
        val dropOldest = RejectedExecutionHandler { task, pool ->
            if (pool.isShutdown) return@RejectedExecutionHandler
            if (pool.queue.poll() != null) onDrop()
            pool.execute(task)
        }
        return ThreadPoolExecutor(threads, threads, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(maxWaiting), dropOldest)
    }
}
