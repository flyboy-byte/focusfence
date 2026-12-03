package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Test

class VerifierInputTest {
    @Test
    fun aTallScreenIsCroppedToItsMiddleSquare() =
        assertEquals(ImageRegions.Box(0, 660, 1080, 1740), VerifierInput.centerSquare(1080, 2400))

    @Test
    fun channelsRunFromMinusOneToOne() {
        assertEquals(-1f, VerifierInput.normalize(0), 1e-6f)
        assertEquals(1f, VerifierInput.normalize(255), 1e-6f)
    }
}
