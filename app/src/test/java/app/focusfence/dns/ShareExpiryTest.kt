package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareExpiryTest {
    @Test fun failedAndExpiredAreNamed() {
        assertEquals(ShareState.State.FAILED, ShareState.of("json", 0, null, 10, failedMs = 5))
        assertEquals(ShareState.State.NOTE_WINDOW, ShareState.of("json", 20, null, 10, failedMs = 5))
        assertEquals(ShareState.State.ON_SERVER, ShareState.of(null, 0, 9, 10, failedMs = 5))
        assertEquals(ShareState.State.EXPIRED, ShareState.of(null, 0, null, 10, expiredMs = 8))
        assertFalse(ShareState.expired(1, 1 + ShareState.EXPIRE_MS))
        assertTrue(ShareState.expired(1, 2 + ShareState.EXPIRE_MS))
        assertFalse(ShareState.expired(0, Long.MAX_VALUE))
    }

    @Test fun manualShareMarksTheCard() {
        val scores = ReviewPolicy.shared("porn=0.500,q=0,f=0", "123-abcd")
        assertEquals(true, ReviewPolicy.queued(scores))
        assertEquals("123-abcd", ReviewPolicy.shareId(scores))
        assertEquals(ReviewPolicy.Status.QUEUED, ReviewPolicy.status(scores))
    }
}
