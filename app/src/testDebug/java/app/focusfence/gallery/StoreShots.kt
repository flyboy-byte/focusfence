package app.focusfence.gallery

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import app.focusfence.GoalsActivity
import app.focusfence.MainActivity
import app.focusfence.OnboardingActivity
import app.focusfence.R
import app.focusfence.StrictModeActivity
import app.focusfence.data.BlocklistStore
import app.focusfence.data.EventLog
import app.focusfence.data.GoalStore
import app.focusfence.data.StrictStore
import app.focusfence.dns.BlockRule
import app.focusfence.dns.Goals
import app.focusfence.vpn.DnsVpnService
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The store screenshots (`fastlane/.../phoneScreenshots`): the app's real screens in the Nord theme with made-up data.
 * Not a check; it runs only when asked:
 * `FF_STORE_SHOTS=1 ./gradlew testDebugUnitTest --rerun --tests '*StoreShots*'`, then look at the pictures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h840dp-notlong-xxhdpi")
class StoreShots {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun madeUpData() {
        assumeTrue(System.getenv("FF_STORE_SHOTS") != null)
        EventLog.init(app)
        BlocklistStore.prefs(app).edit().putBoolean(OnboardingActivity.KEY_ONBOARDED, true).commit()
        // The state of a phone whose filter is running: there is no VPN in this renderer.
        DnsVpnService::class.java.getDeclaredField("isRunning").apply { isAccessible = true }.setBoolean(null, true)
        DnsVpnService::class.java.getDeclaredField("health").apply { isAccessible = true }.set(null, "ok")
        DnsVpnService.blockedCount.set(128)
        val power = app.getSystemService(android.os.PowerManager::class.java)
        org.robolectric.Shadows.shadowOf(power).setIgnoringBatteryOptimizations(app.packageName, true)
        BlocklistStore.upsert(app, BlockRule.decode("news.example.com|b|30")!!)
        BlocklistStore.upsert(app, BlockRule.decode("video.example.com|1320|420")!!)
        BlocklistStore.upsert(app, BlockRule.decode("social.example.com")!!)
        val today = GoalStore.today()
        val monday = Goals.weekStart(today) - 7
        val goals = listOf(
            Goals.Goal("g1", "Off my phone by 11", 5, monday, setOf(0, 1, 2, 4, 5, 6).map { monday + it }.toSet() + today, setOf(monday + 3)),
            Goals.Goal("g2", "Read before bed", 4, monday, setOf(0, 2, 3, 6).map { monday + it }.toSet()),
        )
        app.getSharedPreferences("focusfence_goals", 0).edit().putString("goals", goals.joinToString("\u001E") { Goals.encode(it) }).commit()
        StrictStore.setEnabled(app, true)
    }

    private fun save(a: Activity, name: String) {
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("../fastlane/metadata/android/en-US/images/phoneScreenshots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun <T : Activity> screen(c: Class<T>, name: String, then: (T) -> Unit = {}) {
        val ctl = Robolectric.buildActivity(c)
        ctl.get().setTheme(R.style.Theme_FocusFence_Nord)
        val a = ctl.setup().get()
        then(a)
        save(a, name)
    }

    private fun tab(id: Int, name: String) = screen(MainActivity::class.java, name) {
        it.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottomNav).selectedItemId = id
    }

    @Test fun home() = tab(R.id.nav_home, "1")
    @Test fun blocking() = tab(R.id.nav_blocklist, "2")

    /** What someone supporting you sees: the partner gallery's invented people. */
    @Test fun partner() = screen(GalleryHost::class.java, "3") {
        val board = (PartnerGallery.build(it) as LinearLayout).let { row -> row.getChildAt(0).also(row::removeView) }
        it.setContentView(board, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Last week, so the row of days is full. */
    @Test fun goals() = screen(GoalsActivity::class.java, "4") { it.findViewById<View>(R.id.weekPrev).performClick() }
    @Test fun strict() = screen(StrictModeActivity::class.java, "5")
}

class GalleryHost : androidx.appcompat.app.AppCompatActivity()
