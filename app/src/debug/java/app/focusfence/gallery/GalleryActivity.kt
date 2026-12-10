package app.focusfence.gallery

import android.os.Bundle
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity

/** Debug builds only: `adb shell am start -n com.flyboybyte.focusfence/app.focusfence.gallery.GalleryActivity`. */
class GalleryActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ScrollView(this).apply { addView(ComponentGallery.build(context)) })
    }
}
