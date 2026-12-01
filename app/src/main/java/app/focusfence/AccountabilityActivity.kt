package app.focusfence

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/** Opens [AccountabilityFragment] on its own (notifications and links open it); [MainActivity] shows it as a tab. */
class AccountabilityActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(android.R.id.content, AccountabilityFragment()).commit()
        }
    }

    /** A second invite link while this is open: the fragment reads it in onResume. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}
