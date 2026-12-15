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
        partnerScreen = partnerOnly()
        if (partnerScreen) showPartnerScreen()
        else if (savedInstanceState == null) {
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

        // Someone who joined a report from an invite link before ever opening the app is a partner: no setup for them.
        if (!onboarded && !partnerScreen) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
    }

    /** Whether this screen shows the partner screen; checked again on return (a join, the filter turned on). */
    private var partnerScreen = false

    private fun partnerOnly(): Boolean {
        val prefs = BlocklistStore.prefs(this)
        return app.focusfence.dns.PartnerView.show(
            ownDevice = app.focusfence.sync.SyncStore.watchedItself(this),
            filterOn = app.focusfence.vpn.DnsVpnService.isRunning,
            choseFull = prefs.getBoolean(KEY_FULL_APP, false),
            reports = app.focusfence.sync.SyncStore.seen(this).size,
            choseSupport = prefs.getBoolean(KEY_SUPPORT_ONLY, false),
            chosePartner = prefs.getBoolean(KEY_PARTNER_SCREEN, false),
        )
    }

    private fun showPartnerScreen() {
        binding.bottomNav.visibility = android.view.View.GONE
        supportActionBar?.title = getString(R.string.ph_people)
        invalidateOptionsMenu()
        supportFragmentManager.beginTransaction().replace(R.id.fragmentContainer, app.focusfence.ui.PartnerHomeFragment()).commit()
    }

    override fun onResume() {
        super.onResume()
        val now = partnerOnly()
        if (now == partnerScreen) return
        partnerScreen = now
        if (now) showPartnerScreen() else showFullApp()
    }

    private fun showFullApp() {
        binding.bottomNav.visibility = android.view.View.VISIBLE
        invalidateOptionsMenu()
        binding.bottomNav.selectedItemId = R.id.nav_home
        supportFragmentManager.beginTransaction().replace(R.id.fragmentContainer, HomeFragment()).commit()
    }

    /**
     * "Protect this phone too" / "Full app" on the partner screen: the full app from now on. First-run setup only for
     * someone who skipped it as a partner; a phone that's already protected just gets its tabs back.
     */
    fun useFullApp() {
        val prefs = BlocklistStore.prefs(this)
        val setUp = !prefs.getBoolean(KEY_SUPPORT_ONLY, false) || app.focusfence.vpn.DnsVpnService.isRunning ||
            app.focusfence.sync.SyncStore.watchedItself(this)
        prefs.edit().putBoolean(KEY_FULL_APP, true).putBoolean(KEY_PARTNER_SCREEN, false).apply()
        partnerScreen = false
        showFullApp()
        if (!setUp) startActivity(Intent(this, OnboardingActivity::class.java))
    }

    /** Settings → Simple partner screen. */
    fun usePartnerScreen() {
        BlocklistStore.prefs(this).edit().putBoolean(KEY_PARTNER_SCREEN, true).putBoolean(KEY_FULL_APP, false).apply()
        partnerScreen = partnerOnly()
        if (partnerScreen) showPartnerScreen()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The partner screen has no tabs; it shows an update offer itself.
        if (partnerScreen) { intent.removeExtra(EXTRA_TAB); intent.removeExtra(EXTRA_SHOW_UPDATE); return }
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
        // The Guide is about protecting this phone; a partner doesn't need it.
        menuInflater.inflate(if (partnerScreen) R.menu.menu_partner else R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_join) {
            startActivity(Intent(this, PartnerJoinActivity::class.java))
            return true
        }
        if (item.itemId == R.id.action_partner_settings) {
            (supportFragmentManager.findFragmentById(R.id.fragmentContainer) as? app.focusfence.ui.PartnerHomeFragment)?.showSettings()
            return true
        }
        if (item.itemId == R.id.action_help) {
            startActivity(Intent(this, SetupActivity::class.java))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        const val EXTRA_SHOW_UPDATE = "show_update"
        /** Chose the full app from the partner screen: never show the partner screen again. */
        const val KEY_FULL_APP = "full_app"
        /** Said at first run they're here to support someone: the partner screen, even before joining. */
        const val KEY_SUPPORT_ONLY = "support_only"
        /** Turned the partner screen on in Settings: shown while this phone follows anyone, protected or not. */
        const val KEY_PARTNER_SCREEN = "partner_screen"
        /** A bottom-nav item id (R.id.nav_settings...) to open on. */
        const val EXTRA_TAB = "tab"

        fun tabIntent(context: android.content.Context, itemId: Int) =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_TAB, itemId).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
