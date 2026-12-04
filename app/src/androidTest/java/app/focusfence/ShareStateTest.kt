package app.focusfence

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusfence.dns.ShareState
import app.focusfence.sync.ShareQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Plan 21, R4: a share's card follows the real files and ledger, through a failure and a success. */
@RunWith(AndroidJUnit4::class)
class ShareStateTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun queuedFailedSendingOnServer() {
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val id = ShareQueue.enqueue(ctx, ShareQueue.thumbnail(bmp), 1L, "Test", "test", 50, "")
        fun state() = ShareQueue.state(ctx, id, System.currentTimeMillis()).first
        assertEquals(ShareState.State.WAITING, state())
        val file = ShareQueue.pending(ctx).first { it.name.startsWith(id) }
        val claimed = requireNotNull(ShareQueue.claim(ctx, file))
        assertEquals(ShareState.State.SENDING, state())
        ShareQueue.release(ctx, claimed)
        assertEquals(ShareState.State.FAILED, state())
        ShareQueue.sent(ctx, requireNotNull(ShareQueue.claim(ctx, ShareQueue.pending(ctx).first { it.name.startsWith(id) })))
        assertEquals(ShareState.State.ON_SERVER, state())
    }

    @Test fun noteCannotChangeOnceARetryPayloadExists() {
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val id = ShareQueue.enqueue(ctx, ShareQueue.thumbnail(bmp), 1L, "Test", "test", 50, "", auto = true)
        bmp.recycle()
        val claimed = requireNotNull(ShareQueue.claim(ctx, ShareQueue.pending(ctx).first { it.name.startsWith(id) }))
        val sealed = ShareQueue.sealed(claimed, "test-key") { "original" }
        ShareQueue.release(ctx, claimed)
        assertFalse(ShareQueue.addNote(ctx, id, "late note"))
        val retry = requireNotNull(ShareQueue.claim(ctx, ShareQueue.pending(ctx).first { it.name.startsWith(id) }))
        assertEquals(sealed, ShareQueue.sealed(retry, "test-key") { error("retry changed payload") })
        ShareQueue.sent(ctx, retry)
    }
}
