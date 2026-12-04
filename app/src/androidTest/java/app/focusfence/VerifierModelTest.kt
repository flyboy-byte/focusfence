package app.focusfence

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusfence.dns.BodyCheck
import app.focusfence.dns.Incident
import app.focusfence.monitor.Verifier
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VerifierModelTest {
    @Test fun packagedModelReturnsNormalizedScoresForTheIncidentPolicy() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLACK)
        val score = try { requireNotNull(Verifier.score(context, bitmap)) } finally { bitmap.recycle() }
        assertEquals(0.360, score, 0.02)
        assertEquals(Incident.Level.QUIET, Incident().level("test.app", "body", 0, 1, BodyCheck.Kind.NUDITY, score))
    }
}
