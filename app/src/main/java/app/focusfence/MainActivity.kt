package app.focusfence

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import app.focusfence.data.BlocklistStore
import app.focusfence.databinding.ActivityMainBinding
import app.focusfence.ui.BlocklistFragment
import app.focusfence.ui.HomeFragment
import app.focusfence.ui.SettingsFragment

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var currentTab = R.id.nav_home

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        binding.bottomNav.setOnItemSelectedListener { item ->
            val fragment: Fragment = when (item.itemId) {
                R.id.nav_blocklist -> BlocklistFragment()
                R.id.nav_partners -> AccountabilityFragment.asTab()
                R.id.nav_monitoring -> MonitoringFragment.asTab()
                R.id.nav_settings -> SettingsFragment()
                else -> HomeFragment()
            }
            supportActionBar?.title = if (item.itemId == R.id.nav_home) getString(R.string.app_name) else item.title
            currentTab = item.itemId
            invalidateOptionsMenu()
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, fragment)
                .commit()
            true
        }
        if (savedInstanceState == null) {
            showUpdateIfAsked(intent)
            binding.bottomNav.selectedItemId = R.id.nav_home
        }

        // A first launch asks in onboarding, once the filter is on and there's a reason to; otherwise ask here.
        val onboarded = BlocklistStore.prefs(this).getBoolean(OnboardingActivity.KEY_ONBOARDED, false)
        if (onboarded && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (!onboarded) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Another screen (the Guide's "Set up" buttons) asks for a tab.
        intent.getIntExtra(EXTRA_TAB, 0).takeIf { it != 0 }?.let { intent.removeExtra(EXTRA_TAB); selectTab(it) }
        if (showUpdateIfAsked(intent)) {
            // Re-create Home so its banner reads the offer again.
            if (binding.bottomNav.selectedItemId == R.id.nav_home) {
                supportFragmentManager.beginTransaction().replace(R.id.fragmentContainer, HomeFragment()).commit()
            } else selectTab(R.id.nav_home)
        }
    }

    /** The update notification opens Home with the banner (2.24). */
    private fun showUpdateIfAsked(i: Intent?): Boolean {
        if (i?.getBooleanExtra(EXTRA_SHOW_UPDATE, false) != true) return false
        i.removeExtra(EXTRA_SHOW_UPDATE)
        app.focusfence.update.Updates.undismiss(this)
        return true
    }

    fun selectTab(itemId: Int) {
        binding.bottomNav.selectedItemId = itemId
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_help) {
            startActivity(Intent(this, SetupActivity::class.java))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        const val EXTRA_SHOW_UPDATE = "show_update"
        /** A bottom-nav item id (R.id.nav_settings...) to open on. */
        const val EXTRA_TAB = "tab"

        fun tabIntent(context: android.content.Context, itemId: Int) =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_TAB, itemId).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
