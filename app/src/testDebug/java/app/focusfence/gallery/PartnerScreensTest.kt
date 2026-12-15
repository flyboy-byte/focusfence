package app.focusfence.gallery

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.focusfence.AccountabilityFragment
import app.focusfence.PartnerJoinActivity
import app.focusfence.PartnerPersonActivity
import app.focusfence.PartnerReportActivity
import app.focusfence.R
import app.focusfence.sync.SyncStore
import app.focusfence.ui.PartnerHomeFragment
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/** The partner screens as the app opens them (plan 29 A), with one stored person. Nothing here reaches a server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w360dp-h800dp-xhdpi")
class PartnerScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        runCatching { androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build()) }
        val now = System.currentTimeMillis()
        SyncStore.saveSeen(app, SyncStore.Seen("p1", "https://localhost:1", "t", "d1", "", "Jordan", now - 9 * 86_400_000L, reportKey = "",
            alerts = "${now - 60_000}\tExplicit words on screen in Example Browser", lastFetchMs = now - 30_000, lastSeenMs = now - 120_000))
    }

    private fun texts(v: View): String = when (v) {
        is ViewGroup -> (0 until v.childCount).joinToString("\n") { texts(v.getChildAt(it)) }
        is TextView -> v.text.toString()
        else -> ""
    }

    private fun shot(a: AppCompatActivity) = texts(a.window.decorView)

    @Test fun onePersonsPage() {
        SyncStore.saveSeen(app, SyncStore.seen(app, "p1")!!.copy(reportKey = "k"))
        val c = Robolectric.buildActivity(PartnerPersonActivity::class.java, Intent().putExtra(PartnerReportActivity.EXTRA_SEEN, "p1")).setup()
        ShadowLooper.idleMainLooper()
        val t = shot(c.get())
        assertTrue(t, t.contains("Explicit words in Example Browser") && t.contains("Let's talk tonight"))
        (c.get().supportFragmentManager.findFragmentById(R.id.partnerScreen) as PartnerHomeFragment).showSettings()
        ShadowLooper.idleMainLooper()
        val sheet = texts(ShadowDialog.getLatestDialog().window!!.decorView)
        assertTrue(sheet, sheet.contains("Send me a test alert"))
        c.pause().stop().destroy()
    }

    @Test fun waitingForTheirPhone() {
        val c = Robolectric.buildActivity(PartnerPersonActivity::class.java, Intent().putExtra(PartnerReportActivity.EXTRA_SEEN, "p1")).setup()
        ShadowLooper.idleMainLooper()
        assertTrue(shot(c.get()).contains("Waiting for their phone"))
        c.pause().stop().destroy()
    }

    @Test fun joinPageOpensFilledIn() {
        val c = Robolectric.buildActivity(PartnerJoinActivity::class.java, Intent().putExtra(AccountabilityFragment.EXTRA_INVITE, "ABCD-1234")).setup()
        ShadowLooper.idleMainLooper()
        val t = shot(c.get())
        assertTrue(t, t.contains("ABCD-1234") && t.contains("Support someone"))
        c.pause().stop().destroy()
    }
}
