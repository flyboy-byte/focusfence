package app.focusfence

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusfence.dns.ShareState
import app.focusfence.sync.ShareQueue
import org.junit.Assert.assertEquals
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
        val claimed = ShareQueue.claim(ctx, file)
        assertEquals(ShareState.State.SENDING, state())
        ShareQueue.release(ctx, claimed)
        assertEquals(ShareState.State.FAILED, state())
        ShareQueue.sent(ctx, ShareQueue.claim(ctx, ShareQueue.pending(ctx).first { it.name.startsWith(id) }))
        assertEquals(ShareState.State.ON_SERVER, state())
    }
}
