package app.focusfence.gallery

import app.focusfence.R
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The component gallery under each fixed theme, compared with the pictures in `src/testDebug/screenshots`. A failure
 * writes a `_compare.png` under `build/outputs/roborazzi`. After an intended look change:
 * `./gradlew testDebugUnitTest -Proborazzi.record`, then look at the new pictures before committing them.
 * The wallpaper theme isn't here: its colours come from the phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w360dp-h1400dp-xhdpi")
class GalleryScreenshotTest {
    private fun shot(name: String, style: Int) {
        // A real activity, so AppCompat inflates the views (icon tints) as it does in the app.
        val controller = org.robolectric.Robolectric.buildActivity(GalleryActivity::class.java)
        controller.get().setTheme(style)
        val activity = controller.setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
        val view = (activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as android.view.ViewGroup).getChildAt(0)
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        bitmap.captureRoboImage("src/testDebug/screenshots/$name.png")
        controller.pause().stop().destroy()
    }

    /** The partner screen (plan 29 A): every state, drawn at 360 dp a screen. */
    private fun partner(name: String, style: Int) {
        val activity = org.robolectric.Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity::class.java).apply { get().setTheme(style) }.setup().get()
        val view = PartnerGallery.build(activity)
        val free = android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
        view.measure(free, free)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        bitmap.captureRoboImage("src/testDebug/screenshots/$name.png")
    }

    @Test fun partnerTerminal() = partner("partner_terminal", R.style.Theme_FocusFence_Terminal)
    @Test fun partnerEightBit() = partner("partner_eightbit", R.style.Theme_FocusFence_EightBit)
    @Test fun partnerNeon() = partner("partner_neon", R.style.Theme_FocusFence_Neon)
    @Test fun partnerNord() = partner("partner_nord", R.style.Theme_FocusFence_Nord)
    @Test fun partnerAmoled() = partner("partner_amoled", R.style.Theme_FocusFence_Amoled)
    @Test fun partnerPaper() = partner("partner_paper", R.style.Theme_FocusFence_Paper)

    @Test fun terminal() = shot("terminal", R.style.Theme_FocusFence_Terminal)
    @Test fun eightBit() = shot("eightbit", R.style.Theme_FocusFence_EightBit)
    @Test fun neon() = shot("neon", R.style.Theme_FocusFence_Neon)
    @Test fun nord() = shot("nord", R.style.Theme_FocusFence_Nord)
    @Test fun amoled() = shot("amoled", R.style.Theme_FocusFence_Amoled)
    @Test fun paper() = shot("paper", R.style.Theme_FocusFence_Paper)
}
