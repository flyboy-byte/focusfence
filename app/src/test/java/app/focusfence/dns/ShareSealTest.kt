package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareSealTest {
    private var sealed = 0
    private fun seal(): String = "blob${++sealed}"

    @Test
    fun aRetrySendsTheSameBytesAndTime() {
        val first = ShareSeal.reuse(null, "k1", 100, ::seal)
        assertEquals(first, ShareSeal.reuse(first.encode(), "k1", 900, ::seal))
        assertEquals(1, sealed)
    }

    @Test
    fun aNewKeyOrAnUnreadableFileSealsAgain() {
        val first = ShareSeal.reuse(null, "k1", 100, ::seal)
        assertEquals(ShareSeal.Sealed(200, "k2", "blob2"), ShareSeal.reuse(first.encode(), "k2", 200, ::seal))
        assertEquals(300L, ShareSeal.reuse("garbage", "k1", 300, ::seal).t)
    }
}
