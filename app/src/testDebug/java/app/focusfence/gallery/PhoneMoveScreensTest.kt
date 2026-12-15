package app.focusfence.gallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.focusfence.PhoneMoveActivity
import app.focusfence.dns.LogJson
import app.focusfence.dns.PhoneMove
import app.focusfence.sync.PhoneMover
import app.focusfence.sync.SyncStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Plan 28: the moving screens as they open, and what each phone keeps or forgets. Nothing here reaches a server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xhdpi")
class PhoneMoveScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        runCatching { androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build()) }
        SyncStore.prefs(app).edit().clear().commit()
    }

    private fun texts(v: View): String = when (v) {
        is ViewGroup -> (0 until v.childCount).joinToString("\n") { texts(v.getChildAt(it)) }
        is TextView -> v.text.toString()
        else -> ""
    }

    private fun open(name: String, mode: String, link: String? = null): String {
        val c = Robolectric.buildActivity(PhoneMoveActivity::class.java, PhoneMoveActivity.intent(app, mode, link)).setup()
        ShadowLooper.idleMainLooper()
        val root = c.get().window.decorView
        // Pictures for a person to look at, only when asked for: MOVE_SHOTS=/some/folder.
        System.getenv("MOVE_SHOTS")?.let { dir ->
            val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(b))
            java.io.File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val t = texts(root)
        c.pause().stop().destroy()
        return t
    }

    private fun follow(id: String, owner: String) =
        SyncStore.saveSeen(app, SyncStore.Seen(id, "https://localhost:1", "t".repeat(32), "d-$id", "", owner, 1, reportKey = "k"))

    private fun pending(state: String = PhoneMove.OPEN) = SyncStore.prefs(app).edit().putString("move_pending", LogJson.encode(linkedMapOf(
        "server" to "https://localhost:1", "move" to "m", "code" to "K7Q4M2XD", "wrapped" to "", "list" to "", "expires" to 1L, "state" to state, "by" to "Sam",
        "at" to System.currentTimeMillis() + 3_000_000))).commit()

    @Test fun newPhoneStartsWithOneQuestion() {
        val t = open("choose", PhoneMoveActivity.NEW)
        assertTrue(t, "I have my old phone" in t && "My old phone is gone" in t)
    }

    @Test fun theOldPhonesQrCodeFillsTheFormIn() {
        val t = open("code", PhoneMoveActivity.NEW, "focusfence://move?server=https%3A%2F%2Fff.example.com&code=K7Q4M2XD")
        assertTrue(t, "K7Q4-M2XD" in t && "ff.example.com" in t)
    }

    @Test fun aCodeForAPartnerIsStillThereWhenTheScreenOpensAgain() {
        pending()
        assertTrue("K7Q4-M2XD" in open("lost", PhoneMoveActivity.NEW))
        pending(PhoneMove.WAITING)
        assertTrue("Sam approved this phone" in open("waiting", PhoneMoveActivity.NEW))
        assertTrue(SyncStore.hasWork(app)) // sync finishes it with the screen closed
        PhoneMover.cancel(app)
        assertFalse(SyncStore.hasWork(app))
    }

    @Test fun aPartnerPicksWhoOnlyWhenThereAreSeveral() {
        follow("p1", "Alex")
        assertTrue("Alex has a new phone" in open("approve", PhoneMoveActivity.APPROVE))
        follow("p2", "Jordan")
        val t = open("who", PhoneMoveActivity.APPROVE)
        assertTrue(t, "Who has a new phone?" in t && "Jordan" in t)
    }

    @Test fun aReplacedPhoneForgetsItsServerAndSaysWhereItWent() {
        fun enrolled() { SyncStore.setServerUrl(app, "https://localhost:1"); SyncStore.setEnrolled(app, "dev", 5); SyncStore.setPartnerCount(app, 2); follow("p1", "Alex") }
        enrolled()
        assertNull(PhoneMover.movedTo(app))
        PhoneMover.movedAway(app, "Pixel 9", byPartner = false)
        assertEquals("Pixel 9", PhoneMover.movedTo(app))
        assertNull(SyncStore.deviceId(app))
        assertFalse(SyncStore.watchedItself(app))
        assertTrue(SyncStore.seen(app).isEmpty())
        // Approved by a partner: the reports it follows never went along, so it keeps them.
        enrolled()
        assertNull(PhoneMover.movedTo(app))
        PhoneMover.movedAway(app, "Pixel 9", byPartner = true)
        assertEquals(1, SyncStore.seen(app).size)
    }

    @Test fun aMoveCanBeStoppedOnlyWhileTheServerSaysItWaits() {
        PhoneMover.saveStoppable(app, org.json.JSONObject("""{"id":"m","label":"Pixel 9","by":"Sam","atMs":${System.currentTimeMillis() + 60_000}}"""))
        assertEquals("Sam", assertNotNullAnd(PhoneMover.stoppable(app)).by)
        PhoneMover.saveStoppable(app, null)
        assertNull(PhoneMover.stoppable(app))
    }

    private fun <T : Any> assertNotNullAnd(v: T?): T { assertNotNull(v); return v!! }
}
