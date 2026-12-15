package app.focusfence

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.focusfence.data.BlocklistStore
import app.focusfence.data.MonitorSettings
import app.focusfence.databinding.ActivityOnboardingBinding
import app.focusfence.dns.SetupStatus
import app.focusfence.ui.SetupRows
import app.focusfence.ui.StatusColors
import app.focusfence.vpn.DnsVpnService

/**
 * First launch (plan 10, journeys 1 and 5, 2026-11-25; plan 25 added the last screen): five short steps that end with the phone protected, instead of
 * seven pages of reading. What it's for (porn accountability), turn the filter on (Android's VPN prompt, then
 * notifications), screen checks (screenshots + AI, which need the accessibility permission), strict mode (changes that
 * loosen anything wait 10 minutes), then just me or with a partner, then a screen that says "Protected" (or what to fix), with a check that it works. Every
 * step can be skipped; the long guide stays under Help (SetupActivity).
 */
class OnboardingActivity : AppCompatActivity() {

    companion object {
        const val KEY_ONBOARDED = "onboarded"
        private const val STEPS = 6
    }

    private lateinit var binding: ActivityOnboardingBinding
    private var index = 0

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) startVpn()
        else Toast.makeText(this, R.string.vpn_permission_denied, Toast.LENGTH_LONG).show()
        render()
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        index = savedInstanceState?.getInt("page") ?: 0

        binding.skipButton.setOnClickListener { done(partner = false) }
        binding.backButton.setOnClickListener { if (index > 0) { index--; render() } }
        binding.nextButton.setOnClickListener { if (index >= STEPS - 1) done(partner = false) else { index++; render() } }
        render()
    }

    override fun onResume() {
        super.onResume()
        render() // back from Android's accessibility settings
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", index)
    }

    private fun render() {
        val b = binding
        b.pageIndicator.text = getString(R.string.onboarding_progress, index + 1, STEPS)
        b.backButton.visibility = if (index == 0) View.INVISIBLE else View.VISIBLE
        b.nextButton.setText(if (index == STEPS - 1) R.string.onb_done_action else R.string.onboarding_next)
        b.skipButton.visibility = if (index == STEPS - 1) View.INVISIBLE else View.VISIBLE
        b.stepAction.visibility = View.GONE
        b.stepAction2.visibility = View.GONE
        b.stepAction3.visibility = View.GONE
        b.stepStatus.visibility = View.GONE
        b.setupRows.visibility = View.GONE
        when (index) {
            0 -> {
                b.pageTitle.setText(R.string.onb_welcome_title)
                b.pageBody.setText(R.string.onb_welcome_body)
                // A partner skips everything about protecting this phone: the simple partner screen and the Join box.
                // Next goes on with the full setup, unchanged.
                action(b.stepAction2, R.string.onb_support, true) {
                    BlocklistStore.prefs(this).edit().putBoolean(MainActivity.KEY_SUPPORT_ONLY, true).putBoolean(KEY_ONBOARDED, true).apply()
                    startActivity(Intent(this, AccountabilityActivity::class.java).putExtra(AccountabilityFragment.EXTRA_JOIN, true))
                    finish()
                }
                // Comes back here afterwards: the filter and screen checks are this phone's own and don't move.
                action(b.stepAction3, R.string.mv_new_title, app.focusfence.sync.SyncStore.deviceId(this) == null) {
                    startActivity(PhoneMoveActivity.intent(this, PhoneMoveActivity.NEW))
                }
            }
            1 -> {
                b.pageTitle.setText(R.string.onb_protect_title)
                b.pageBody.text = getString(R.string.onb_protect_body) + "\n\n" + getString(R.string.perm_vpn)
                val on = DnsVpnService.isRunning
                action(b.stepAction, R.string.onb_protect_action, !on) { requestVpn() }
                // Once it's on, the two things that quietly undo it: Private DNS set to a provider (Android then sends
                // lookups straight there, past the filter) and battery optimisation (the system stops the filter).
                val privateDns = android.provider.Settings.Global.getString(contentResolver, "private_dns_mode") == "hostname"
                when {
                    !on -> status(null, ok = true)
                    privateDns -> {
                        status(R.string.onb_private_dns, ok = false)
                        action(b.stepAction, R.string.onb_private_dns_action, true) {
                            runCatching { startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)) }
                        }
                    }
                    DnsVpnService.alwaysOnState == "lockdown" -> {
                        // Not blocking: some phones work fine with it. But it is the commonest reason the internet "stops".
                        status(R.string.onb_lockdown, ok = false)
                        action(b.stepAction, R.string.onb_lockdown_action, true) {
                            runCatching { startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) }
                        }
                    }
                    !UiUtil.isBatteryExempt(this) -> {
                        status(R.string.onb_battery, ok = false)
                        action(b.stepAction, R.string.onb_battery_action, true) { UiUtil.requestBatteryExemption(this) }
                    }
                    else -> status(R.string.onb_protect_on, ok = true)
                }
            }
            2 -> {
                b.pageTitle.setText(R.string.onb_checks_title)
                b.pageBody.text = getString(R.string.onb_checks_body) + "\n\n" + getString(R.string.setup_shots_cost)
                // Three ways through (plan 24): screenshots and words (the full checks), words only for people who don't
                // want screenshots taken, or neither (skip). Partners' report says which was chosen.
                val shots = MonitorSettings.screenshotsEnabled(this) && MonitorSettings.aiEnabled(this)
                val wanted = shots || MonitorSettings.textEnabled(this)
                val a11y = UiUtil.isUrlFilterEnabled(this)
                when {
                    wanted && a11y -> status(if (shots) R.string.onb_checks_on else R.string.onb_checks_words_on, ok = true)
                    wanted -> {
                        action(b.stepAction, R.string.onb_checks_permission, true) { UiUtil.promptEnableUrlFilter(this) }
                        status(R.string.onb_checks_needs_permission, ok = false)
                    }
                    else -> {
                        action(b.stepAction, R.string.onb_checks_action, true) { enableChecks(screenshots = true) }
                        action(b.stepAction2, R.string.onb_checks_words_action, true) { enableChecks(screenshots = false) }
                    }
                }
            }
            3 -> {
                b.pageTitle.setText(R.string.onb_strict_title)
                b.pageBody.setText(R.string.onb_strict_body)
                val on = app.focusfence.data.StrictStore.isEnabled(this)
                action(b.stepAction, R.string.onb_strict_action, !on) {
                    app.focusfence.data.StrictStore.setEnabled(this, true)
                    render()
                }
                status(if (on) R.string.onb_strict_on else null, ok = true)
            }
            4 -> {
                b.pageTitle.setText(R.string.onb_partner_title)
                b.pageBody.setText(R.string.onb_partner_body)
                // Adding a partner opens its screen; coming back lands on the summary either way.
                action(b.stepAction, R.string.onb_partner_add, true) {
                    index = 5
                    startActivity(Intent(this, AccountabilityActivity::class.java))
                }
                action(b.stepAction2, R.string.onb_partner_me, true) { index = 5; render() }
                if (app.focusfence.sync.SyncStore.partnerCount(this) > 0) status(R.string.mv_partners_here, ok = true)
            }
            else -> {
                // The same list the Guide shows: the filter, anything to fix, then the optional extras.
                val rows = SetupRows.current(this)
                val (title, line) = SetupRows.headline(rows)
                b.pageTitle.setText(title)
                b.pageBody.setText(line)
                b.setupRows.removeAllViews()
                b.setupRows.visibility = View.VISIBLE
                SetupRows.bindAll(this, b.setupRows, rows) { piece ->
                    when (piece) {
                        SetupStatus.Piece.FILTER -> { index = 1; render() }
                        SetupStatus.Piece.SCREEN_CHECKS -> { index = 2; render() }
                        SetupStatus.Piece.STRICT -> { index = 3; render() }
                        else -> SetupRows.openScreen(this, piece)
                    }
                }
            }
        }
        b.bodyScroll.scrollTo(0, 0)
    }

    private fun action(button: android.widget.Button, text: Int, show: Boolean, onClick: () -> Unit) {
        button.visibility = if (show) View.VISIBLE else View.GONE
        button.setText(text)
        button.setOnClickListener { onClick() }
    }

    private fun status(text: Int?, ok: Boolean) {
        val s = binding.stepStatus
        if (text == null) { s.visibility = View.GONE; return }
        s.visibility = View.VISIBLE
        s.setText(text)
        s.setTextColor(if (ok) StatusColors.good(s) else StatusColors.warn(s))
    }

    private fun requestVpn() {
        val consent = VpnService.prepare(this)
        if (consent != null) vpnConsent.launch(consent) else { startVpn(); render() }
    }

    private fun startVpn() {
        ContextCompat.startForegroundService(this, Intent(this, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_START))
        // Notifications matter from here on (unlock windows, flagged screenshots, updates): ask now, with a reason on screen.
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        binding.root.postDelayed({ render() }, 500)
    }

    private fun enableChecks(screenshots: Boolean) {
        MonitorSettings.setText(this, true)
        if (screenshots) {
            MonitorSettings.setScreenshots(this, true)
            MonitorSettings.setAi(this, true)
        }
        if (!UiUtil.isUrlFilterEnabled(this)) UiUtil.promptEnableUrlFilter(this)
        render()
    }

    private fun done(partner: Boolean) {
        BlocklistStore.prefs(this).edit().putBoolean(KEY_ONBOARDED, true).apply()
        if (partner) startActivity(Intent(this, AccountabilityActivity::class.java))
        finish()
    }
}
