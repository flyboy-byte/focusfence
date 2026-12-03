package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RelayPoolTest {
    /** A burst against a dead upstream: the line stays bounded, the oldest go, submitting never waits. */
    @Test fun burstAgainstStuckUpstreamDropsOldestWithoutBlocking() {
        val dropped = AtomicInteger()
        val pool = RelayPool.create(threads = 2, maxWaiting = 10) { dropped.incrementAndGet() }
        val upstream = CountDownLatch(1)
        val ran = Collections.synchronizedList(ArrayList<Int>())
        val start = System.nanoTime()
        for (i in 0 until 10_000) {
            pool.execute { upstream.await(); ran += i }
            assertTrue(pool.queue.size <= 10)
        }
        assertTrue("submitting must not wait for the upstream", System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5))
        assertEquals(10_000 - 2 - 10, dropped.get())
        upstream.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS))
        // The two already running, then the ten newest.
        assertEquals(listOf(0, 1) + (9_990 until 10_000), ran.sorted())
    }

    @Test fun submittingAfterShutdownIsIgnored() {
        val pool = RelayPool.create(threads = 1, maxWaiting = 1) {}
        pool.shutdownNow()
        pool.execute { }
        assertEquals(0, pool.queue.size)
    }
}
