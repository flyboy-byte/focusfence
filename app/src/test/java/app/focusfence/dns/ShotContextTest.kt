package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShotContextTest {
    @Test
    fun aCallBeatsSoundPlaying() {
        assertEquals("call", ShotContext.audio(3, true))
        assertEquals("call", ShotContext.audio(2, false))
        assertEquals("media", ShotContext.audio(0, true))
        assertNull(ShotContext.audio(0, false))
        // Ringing isn't a call yet.
        assertNull(ShotContext.audio(1, false))
    }

    @Test
    fun screensAreNamedAndPopupsAreNot() {
        assertEquals("VideoCallActivity", ShotContext.window("com.example.chat.VideoCallActivity"))
        assertEquals("Outer\$Inner", ShotContext.window("com.example.Outer\$Inner"))
        assertNull(ShotContext.window("android.widget.FrameLayout"))
        assertNull(ShotContext.window("android.view.View"))
        assertNull(ShotContext.window(""))
        assertNull(ShotContext.window(null))
    }

    @Test
    fun partsAreListedStrongestFirstAndWeakOnesLeftOut() {
        val body = mapOf("FEET_EXPOSED" to 0.05, "FEMALE_BREAST_COVERED" to 0.52, "FACE_FEMALE" to 0.8123)
        assertEquals("FACE_FEMALE=0.812,FEMALE_BREAST_COVERED=0.520", ShotContext.parts(body))
        assertNull(ShotContext.parts(mapOf("FEET_EXPOSED" to 0.05)))
        assertNull(ShotContext.parts(null))
    }

    @Test
    fun aFindingSaysWhichInputItCameFrom() {
        val screen = mapOf("BUTTOCKS_EXPOSED" to 0.2)
        val crops = mapOf("BUTTOCKS_EXPOSED" to 0.48)
        assertEquals("part", ShotContext.foundIn("BUTTOCKS_EXPOSED", screen, crops))
        assertEquals("screen", ShotContext.foundIn("BUTTOCKS_EXPOSED", crops, screen))
        assertEquals("part", ShotContext.foundIn("BUTTOCKS_EXPOSED", null, crops))
        assertNull(ShotContext.foundIn(null, screen, crops))
    }
}
