package app.focusfence

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/** Opens [MonitoringFragment] on its own (notifications and links open it); [MainActivity] shows it as a tab. */
class MonitoringActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(android.R.id.content, MonitoringFragment()).commit()
        }
    }
}
