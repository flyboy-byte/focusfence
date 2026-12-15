package app.focusfence.ui

import app.focusfence.dns.HomeStatus
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import app.focusfence.CategoriesActivity
import app.focusfence.UninstallProtectionActivity
import app.focusfence.DiagnosticsActivity
import app.focusfence.MonitoringActivity
import app.focusfence.StrictModeActivity
import app.focusfence.admin.DeviceAdmin
import app.focusfence.data.CategoryStore
import app.focusfence.data.MonitorSettings
import app.focusfence.databinding.RowStatusBinding
import app.focusfence.dns.Categories
import app.focusfence.monitor.UsageCollector
import app.focusfence.dns.GuardPolicy
import app.focusfence.MainActivity
import app.focusfence.R
import app.focusfence.UiUtil
import app.focusfence.data.PauseStore
import app.focusfence.data.BlockedAppsStore
import app.focusfence.data.BlocklistStore
import app.focusfence.data.StrictStore
import app.focusfence.databinding.FragmentHomeBinding
import app.focusfence.dns.StrictLock
import app.focusfence.vpn.DnsVpnService

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val vpnConsentLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                startVpn()
            } else {
                binding.vpnSwitch.isChecked = false
                Toast.makeText(requireContext(), R.string.vpn_permission_denied, Toast.LENGTH_LONG)
                    .show()
            }
        }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshState()
            // Health changes arrive as state broadcasts too.
            if (_binding != null && isAdded) { refreshGoals(); refreshStatusRows() }
        }
    }

    /**
     * Battery (2026-11-25 log): every tick re-sets Home's texts and colours, which redraws the screen, and drawing
     * the app's own screens was ~40% of its screen-on CPU. So a second-by-second tick only while a strict-mode
     * countdown is on screen; otherwise every 15 s (blocked count, "synced N min ago"). State changes still arrive
     * at once as broadcasts.
     */
    private val ticker = object : Runnable {
        override fun run() {
            refreshStrict()
            refreshState()
            val ctx = context ?: return
            val counting = when (StrictStore.state(ctx)) {
                is StrictLock.State.Pending, is StrictLock.State.Unlocked -> true
                else -> false
            }
            _binding?.root?.postDelayed(this, if (counting) 1_000L else 15_000L)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.vpnSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked == DnsVpnService.isRunning) return@setOnCheckedChangeListener
            if (checked) {
                requestVpn()
            } else {
                binding.vpnSwitch.isChecked = true // revert; stop only once the guard is satisfied
                UiUtil.guard(requireContext(), GuardPolicy.Action.TURN_OFF_VPN) { stopVpn() }
            }
        }

        // Strict mode is one line here; turning it off, and the per-action friction, live on its own screen.
        binding.strictCard.setOnClickListener { startActivity(Intent(requireContext(), StrictModeActivity::class.java)) }
        val openGoals = View.OnClickListener { startActivity(Intent(requireContext(), app.focusfence.GoalsActivity::class.java)) }
        binding.goalsCard.setOnClickListener(openGoals)
        binding.goalsActionButton.setOnClickListener(openGoals)
        binding.strictActionButton.setOnClickListener {
            val context = requireContext()
            when (StrictStore.state(context)) {
                is StrictLock.State.Off -> StrictStore.setEnabled(context, true)
                is StrictLock.State.Locked -> StrictStore.requestUnlock(context)
                is StrictLock.State.Pending -> StrictStore.cancelUnlock(context)
                is StrictLock.State.Unlocked -> StrictStore.cancelUnlock(context) // relock early; logs "relocked"
            }
            // Restart the ticker so a countdown that just began updates every second straight away.
            binding.root.removeCallbacks(ticker)
            ticker.run()
        }
        binding.updateNotesToggle.setOnClickListener {
            val open = binding.updateNotes.visibility != View.VISIBLE
            binding.updateNotes.visibility = if (open) View.VISIBLE else View.GONE
        }
        FilterCheckUi.attach(requireActivity(), binding.heroCheck)
        binding.weekCard.setOnClickListener { startActivity(Intent(requireContext(), app.focusfence.StatsActivity::class.java)) }

        binding.accessibilityActionButton.setOnClickListener {
            UiUtil.promptEnableUrlFilter(requireContext())
        }
        binding.dataSaverActionButton.setOnClickListener {
            app.focusfence.UiUtil.openDataSaverSettings(requireContext())
        }
        binding.listsActionButton.setOnClickListener {
            startActivity(Intent(requireContext(), app.focusfence.CategoriesActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            requireContext(),
            stateReceiver,
            IntentFilter(DnsVpnService.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Opening the app after an update that killed the tunnel: bring it back if the owner had it on
        // (only when the one-time consent is still granted; otherwise the switch stays off and the user taps it).
        if (app.focusfence.vpn.VpnKeeper.mayAutoStart(requireContext(), app.focusfence.dns.VpnRevive.AutoWhy.OPENED) &&
            VpnService.prepare(requireContext()) == null
        ) startVpn()
        refreshState()
        refreshStrict()
        refreshGoals()
        refreshAttention()
        refreshStatusRows()
        refreshUpdateBanner()
        askAboutUpdates()
        // Like Tokalot: every launch looks for a new version (then every 20 minutes) and shows it right here.
        app.focusfence.update.Updates.checkInBackground(requireContext(), opened = true) {
            activity?.runOnUiThread { refreshUpdateBanner() }
        }
        binding.root.postDelayed(ticker, 1000)
        app.focusfence.update.Installer.observe(installWatch)
    }

    override fun onPause() {
        super.onPause()
        app.focusfence.update.Installer.stopObserving(installWatch)
        binding.root.removeCallbacks(ticker)
        requireContext().unregisterReceiver(stateReceiver)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun refreshState() {
        val b = _binding ?: return
        val context = context ?: return
        val running = DnsVpnService.isRunning
        if (b.vpnSwitch.isChecked != running) b.vpnSwitch.isChecked = running
        // A filter problem (bypassed, lockdown, failing) or broken screen checks must never look green.
        val overall = Health.overall(context)
        val problem = overall == HomeStatus.Overall.FILTER_PROBLEM
        val broken = overall == HomeStatus.Overall.CHECKS_BROKEN
        val paused = overall == HomeStatus.Overall.PAUSED
        val good = overall == HomeStatus.Overall.PROTECTED
        b.heroTitle.setText(
            when (overall) {
                HomeStatus.Overall.PROTECTED -> R.string.hero_on
                HomeStatus.Overall.PAUSED -> R.string.hero_paused
                HomeStatus.Overall.CHECKS_BROKEN -> R.string.hero_checks
                HomeStatus.Overall.FILTER_PROBLEM -> R.string.hero_problem
                HomeStatus.Overall.OFF -> R.string.hero_off
            }
        )
        b.statusText.text = when {
            !running -> getString(R.string.status_inactive)
            problem -> getString(R.string.home_hero_problem_sub)
            paused -> getString(R.string.home_hero_paused_sub)
            broken -> getString(R.string.hero_checks_sub)
            StrictStore.state(context) is StrictLock.State.Off -> getString(R.string.home_hero_on_sub)
            else -> getString(R.string.home_hero_on_strict_sub)
        }
        fun attr(a: Int) = com.google.android.material.color.MaterialColors.getColor(b.heroCard, a)
        val v = b.heroCard
        // Three looks: working (primary), needs you (tertiary), off or failing (error).
        val container = when {
            good -> StatusColors.goodContainer(v)
            broken || paused -> attr(com.google.android.material.R.attr.colorTertiaryContainer)
            else -> attr(com.google.android.material.R.attr.colorErrorContainer)
        }
        val onContainer = when {
            good -> StatusColors.onGoodContainer(v)
            broken || paused -> attr(com.google.android.material.R.attr.colorOnTertiaryContainer)
            else -> attr(com.google.android.material.R.attr.colorOnErrorContainer)
        }
        val muted = if (good) StatusColors.goodContainerMuted(v) else onContainer
        val accent = when {
            good -> attr(androidx.appcompat.R.attr.colorPrimary)
            broken || paused -> attr(com.google.android.material.R.attr.colorTertiary)
            else -> attr(androidx.appcompat.R.attr.colorError)
        }
        val onAccent = when {
            good -> attr(com.google.android.material.R.attr.colorOnPrimary)
            broken || paused -> attr(com.google.android.material.R.attr.colorOnTertiary)
            else -> attr(com.google.android.material.R.attr.colorOnError)
        }
        b.vpnSwitchLabel.setTextColor(onContainer)
        v.setOnClickListener(if (broken) View.OnClickListener { startActivity(Intent(context, MonitoringActivity::class.java)) } else null)
        v.isClickable = broken
        b.heroCard.setCardBackgroundColor(container)
        b.heroTitle.setTextColor(onContainer)
        b.statusText.setTextColor(muted)
        b.heroIconBg.background.mutate().setTint(accent)
        b.heroIcon.setColorFilter(onAccent)

        refreshPause(b, context, running)
        b.heroCheck.visibility = if (running) View.VISIBLE else View.GONE
        b.heroCheck.setTextColor(onContainer)
        b.heroDetail.visibility = if (running) View.VISIBLE else View.GONE
        if (running) {
            val partners = partnerCount(context)
            val lastSync = app.focusfence.sync.SyncStore.lastOk(context)
            val n = DnsVpnService.blockedCount.get().toInt()
            val blocked = resources.getQuantityString(R.plurals.home_detail_blocked, n, n)
            b.heroDetail.text = when {
                partners == 0 -> blocked
                lastSync == 0L -> getString(R.string.home_detail_partner_waiting, blocked)
                else -> getString(
                    R.string.home_detail_partner_synced, blocked,
                    android.text.format.DateUtils.getRelativeTimeSpanString(lastSync, System.currentTimeMillis(), 60_000L).toString().lowercase(),
                )
            }
            b.heroDetail.setTextColor(muted)
        }
    }

    /** Plan 30: the pause bar. Ticks once a second with the rest of Home, which is also what ends a pause that ran out. */
    private fun refreshPause(b: FragmentHomeBinding, context: Context, running: Boolean) {
        b.pauseButton.visibility = if (running) View.VISIBLE else View.GONE
        if (!running) return
        if (PauseStore.endIfOver(context)) UiUtil.restartVpnIfRunning(context)
        val left = PauseStore.remainingMs(context)
        if (left > 0) {
            b.pauseButton.text = getString(R.string.pause_bar_running, String.format(java.util.Locale.US, "%d:%02d", left / 60_000, left / 1000 % 60))
            b.pauseButton.setOnClickListener {
                if (PauseStore.end(context, early = true)) UiUtil.restartVpnIfRunning(context)
                refreshState()
            }
        } else {
            b.pauseButton.setText(R.string.pause_bar_start)
            b.pauseButton.setOnClickListener { askToPause(context) }
        }
    }

    private fun askToPause(context: Context) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pause_confirm_title)
            .setMessage(R.string.pause_confirm_body)
            .setPositiveButton(R.string.pause_confirm_yes) { _, _ ->
                val go = { PauseStore.start(context); UiUtil.restartVpnIfRunning(context); refreshState() }
                // Two in any 24 hours start at once; after that strict mode's wait applies.
                if (PauseStore.freeLeft(context) > 0) go() else UiUtil.guard(context, app.focusfence.dns.GuardPolicy.Action.PAUSE_BLOCKING) { go() }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Whether partners could be watching: the phone is on a server (who they are is the server's list). */
    private fun partnerCount(context: Context): Int =
        if (app.focusfence.sync.SyncStore.deviceId(context) != null) 1 else 0

    /** Plan 23: today's goals in one line. Colour only for state: primary once everything due today is done. */
    private fun refreshGoals() {
        val b = _binding ?: return
        val goals = app.focusfence.data.GoalStore.all(requireContext())
        val today = app.focusfence.data.GoalStore.today()
        val (done, due) = app.focusfence.dns.Goals.today(goals, today)
        // Until the filter is on, Home asks for one thing. Goals someone already set stay.
        val started = DnsVpnService.isRunning
        b.goalsCard.visibility = if (started || goals.isNotEmpty()) View.VISIBLE else View.GONE
        b.weekCard.visibility = if (started) View.VISIBLE else View.GONE
        b.layersCount.visibility = if (started) View.VISIBLE else View.GONE
        b.goalsStatusText.text = when {
            goals.isEmpty() -> getString(R.string.home_goals_none)
            done == due -> getString(R.string.home_goals_all_done)
            else -> getString(R.string.home_goals_today, done, due)
        }
        b.goalsActionButton.setText(if (goals.isEmpty()) R.string.home_goals_add else R.string.home_goals_open)
        val allDone = goals.isNotEmpty() && done == due
        b.goalsIcon.imageTintList = android.content.res.ColorStateList.valueOf(
            if (allDone) app.focusfence.ui.StatusColors.good(b.goalsIcon)
            else com.google.android.material.color.MaterialColors.getColor(b.goalsIcon, com.google.android.material.R.attr.colorOnSurfaceVariant))
    }

    private fun refreshStrict() {
        val b = _binding ?: return
        val context = context ?: return
        val state = StrictStore.state(context)
        fun attr(a: Int) = com.google.android.material.color.MaterialColors.getColor(b.strictCard, a)
        val on = state !is StrictLock.State.Off
        b.strictIcon.setColorFilter(
            attr(if (on) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurfaceVariant)
        )
        when (state) {
            is StrictLock.State.Off -> {
                b.strictStatusText.text = getString(R.string.home_strict_off)
                b.strictActionButton.text = getString(R.string.home_strict_turn_on)
            }
            is StrictLock.State.Locked -> {
                b.strictStatusText.text = getString(R.string.home_strict_locked)
                b.strictActionButton.text = getString(R.string.home_strict_unlock)
            }
            is StrictLock.State.Pending -> {
                b.strictStatusText.text = getString(R.string.home_strict_pending, UiUtil.formatCountdown(state.remainingMs))
                b.strictActionButton.text = getString(android.R.string.cancel)
            }
            is StrictLock.State.Unlocked -> {
                b.strictStatusText.text = getString(R.string.home_strict_unlocked, UiUtil.formatCountdown(state.remainingMs))
                b.strictActionButton.text = getString(R.string.home_strict_relock)
            }
        }
    }

    private enum class Layer { ON, OFF, ATTENTION }

    /**
     * The layers at a glance: one row each, opening the screen that controls it. Rebuilt on resume (states only
     * change in those screens) and on state broadcasts, not on the 1 s ticker.
     */
    private fun refreshStatusRows() {
        val b = _binding ?: return
        val context = requireContext()
        b.statusContainer.removeAllViews()
        var on = 0
        var total = 0

        fun row(labelRes: Int, state: Layer, value: String, target: Class<*>?, onClick: (() -> Unit)? = null) {
            val r = RowStatusBinding.inflate(layoutInflater, b.statusContainer, true)
            val (icon, color) = when (state) {
                Layer.ON -> R.drawable.ic_check_circle to StatusColors.good(r.root)
                Layer.ATTENTION -> R.drawable.ic_alert_circle to StatusColors.warn(r.root)
                Layer.OFF -> R.drawable.ic_circle_outline to
                    com.google.android.material.color.MaterialColors.getColor(r.root, com.google.android.material.R.attr.colorOutline)
            }
            r.statusIcon.setImageResource(icon)
            r.statusIcon.setColorFilter(color)
            r.statusLabel.setText(labelRes)
            r.statusValue.text = value
            if (state == Layer.ATTENTION) r.statusValue.setTextColor(color)
            r.root.contentDescription = getString(labelRes) + ": " + value
            r.root.setOnClickListener { if (onClick != null) onClick() else if (target != null) startActivity(Intent(context, target)) }
            total++
            if (state == Layer.ON) on++
        }

        // Filter, screen checks and partners are three separate things, each with its own state and way to fix it.
        filterRow(context, ::row)

        val policies = CategoryStore.policies(context).values
        val bundlesOn = policies.count { it != Categories.Policy.OFF }
        val bundlesBlocking = policies.count { it == Categories.Policy.BLOCK }
        row(
            R.string.home_row_bundles, if (bundlesOn > 0) Layer.ON else Layer.OFF,
            if (bundlesOn == 0) getString(R.string.home_off) else getString(R.string.home_lists_blocking, bundlesBlocking),
            CategoriesActivity::class.java,
        )

        val partners = partnerCount(context)
        val syncError = app.focusfence.sync.SyncStore.lastError(context) != null
        val lastOk = app.focusfence.sync.SyncStore.lastOk(context)
        val unreachable = app.focusfence.dns.SyncSteps.failedPartners(app.focusfence.sync.SyncStore.steps(context)).isNotEmpty()
        row(
            R.string.home_row_partners,
            when {
                partners == 0 && !unreachable -> Layer.OFF
                syncError || unreachable -> Layer.ATTENTION
                else -> Layer.ON
            },
            when {
                partners == 0 && !unreachable -> getString(R.string.home_off)
                syncError && lastOk > 0 -> getString(R.string.home_partners_error_since,
                    android.text.format.DateUtils.getRelativeTimeSpanString(lastOk, System.currentTimeMillis(), 60_000L).toString().lowercase())
                syncError -> getString(R.string.home_partners_sync_error)
                unreachable -> getString(R.string.home_partners_report_down)
                else -> resources.getQuantityString(R.plurals.home_partners_short, partners, partners)
            },
            app.focusfence.AccountabilityActivity::class.java,
        )

        val shots = MonitorSettings.screenshotsEnabled(context)
        val text = MonitorSettings.textEnabled(context)
        val checks = Health.checks(context)
        row(
            R.string.home_row_monitoring,
            when (checks) {
                app.focusfence.dns.HomeStatus.Checks.ON -> Layer.ON
                app.focusfence.dns.HomeStatus.Checks.OFF -> Layer.OFF
                else -> Layer.ATTENTION
            },
            getString(
                when (checks) {
                    app.focusfence.dns.HomeStatus.Checks.OFF -> R.string.home_off
                    app.focusfence.dns.HomeStatus.Checks.UNSUPPORTED -> R.string.home_mon_unsupported
                    app.focusfence.dns.HomeStatus.Checks.NO_ACCESSIBILITY -> R.string.home_mon_no_a11y
                    app.focusfence.dns.HomeStatus.Checks.SERVICE_STOPPED -> R.string.home_mon_service_stopped
                    app.focusfence.dns.HomeStatus.Checks.NO_APPS -> R.string.home_mon_no_apps
                    app.focusfence.dns.HomeStatus.Checks.FAILING -> R.string.home_mon_failing
                    app.focusfence.dns.HomeStatus.Checks.NO_PICTURE_ALERTS -> R.string.home_mon_no_picture_alerts
                    app.focusfence.dns.HomeStatus.Checks.ON ->
                        if (shots && text) R.string.home_mon_both else if (shots) R.string.home_mon_shots else R.string.home_mon_text
                }
            ),
            MonitoringActivity::class.java,
        )

        val admin = DeviceAdmin.isDeviceOwner(context) || DeviceAdmin.isAdminActive(context)
        row(
            R.string.home_row_managed, if (admin) Layer.ON else Layer.OFF,
            getString(if (admin) R.string.home_on else R.string.home_off),
            UninstallProtectionActivity::class.java,
        )

        val timeline = UsageCollector.hasAccess(context)
        row(
            R.string.home_row_timeline, if (timeline) Layer.ON else Layer.OFF,
            getString(if (timeline) R.string.home_on else R.string.home_off),
            // On: the screen that shows the app time; off: Diagnostics, which has the Usage access switch.
            if (timeline) app.focusfence.StatsActivity::class.java else DiagnosticsActivity::class.java,
        )

        // Battery optimization: the most common reason protection silently stops. Not optional, so "needs you".
        val exempt = UiUtil.isBatteryExempt(context)
        row(
            R.string.home_row_battery, if (exempt) Layer.ON else Layer.ATTENTION,
            getString(if (exempt) R.string.home_battery_ok else R.string.home_battery_fix),
            null,
        ) { if (!exempt) UiUtil.requestBatteryExemption(requireContext()) }

        b.layersCount.text = getString(R.string.home_layers_count, on, total)
    }

    private fun filterRow(context: Context, row: (Int, Layer, String, Class<*>?, (() -> Unit)?) -> Unit) {
        val running = DnsVpnService.isRunning
        val health = DnsVpnService.health
        val filter = app.focusfence.dns.HomeStatus.filter(
            running, android.os.SystemClock.elapsedRealtime() < DnsVpnService.restartingUntil,
            !running && app.focusfence.vpn.VpnKeeper.otherVpnActive(context),
            app.focusfence.vpn.VpnWanted.get(context), app.focusfence.vpn.VpnWanted.revoked(context),
        ) { VpnService.prepare(context) != null }
        val state = when (filter) {
            app.focusfence.dns.HomeStatus.Filter.RUNNING -> when (health) {
                "ok" -> Layer.ON
                "offline" -> Layer.OFF
                else -> Layer.ATTENTION
            }
            app.focusfence.dns.HomeStatus.Filter.OFF -> Layer.OFF
            else -> Layer.ATTENTION
        }
        val value = getString(
            when (filter) {
                app.focusfence.dns.HomeStatus.Filter.RUNNING -> when (health) {
                    "ok" -> R.string.home_on
                    "offline" -> R.string.home_health_offline
                    "degraded" -> R.string.home_health_degraded
                    "upstream_down" -> R.string.home_health_down
                    "silent" -> R.string.home_health_silent
                    "bypassed" -> R.string.home_health_bypassed
                    "lockdown" -> R.string.home_health_lockdown
                    else -> R.string.home_health_off
                }
                app.focusfence.dns.HomeStatus.Filter.RESTARTING -> R.string.home_filter_restarting
                app.focusfence.dns.HomeStatus.Filter.OTHER_VPN -> R.string.home_filter_other_vpn
                app.focusfence.dns.HomeStatus.Filter.NEEDS_PERMISSION -> R.string.home_filter_permission
                app.focusfence.dns.HomeStatus.Filter.STOPPED -> R.string.home_filter_stopped
                app.focusfence.dns.HomeStatus.Filter.OFF -> R.string.home_off
            }
        )
        row(R.string.home_row_filter, state, value, if (running) DiagnosticsActivity::class.java else null,
            if (running) null else ({ requestVpn() }))
    }

    private fun askAboutUpdates() {
        val slot = _binding?.updateAskSlot ?: return
        if (slot.childCount > 0 || !app.focusfence.update.Updates.shouldAsk(requireContext())) return
        app.focusfence.update.UpdateAsk.show(slot) {
            app.focusfence.update.Updates.checkInBackground(requireContext(), opened = true) {
                activity?.runOnUiThread { refreshUpdateBanner() }
            }
        }
    }

    private fun refreshUpdateBanner() {
        val b = _binding ?: return
        val context = requireContext()
        val offer = app.focusfence.update.Updates.pendingOffer(context)
        b.updateCard.visibility = if (offer == null) View.GONE else View.VISIBLE
        if (offer == null) return
        b.updateTitle.text = getString(R.string.update_banner_title, offer.version.substringBefore('-'))
        b.updateNotesToggle.text = if (offer.size > 0) getString(R.string.update_size_whats_new,
            android.text.format.Formatter.formatShortFileSize(context, offer.size)) else getString(R.string.update_whats_new)
        b.updateNotes.text = offer.notes.ifEmpty { getString(R.string.update_no_notes) }
        // 2.24: download, checks and Android's confirmation all start from here; progress shows in the banner.
        b.updateButton.setOnClickListener {
            app.focusfence.update.Updates.resetIgnores(context)
            app.focusfence.update.Updates.install(requireActivity(), offer)
        }
        b.updateDismiss.setOnClickListener {
            if (app.focusfence.update.Updates.dismissBanner(context, offer.tag)) {
                android.widget.Toast.makeText(context, R.string.update_checks_off, android.widget.Toast.LENGTH_LONG).show()
            }
            refreshUpdateBanner()
        }
        showInstall(app.focusfence.update.Installer.state)
    }

    private val installWatch: (app.focusfence.update.Installer.State) -> Unit = { showInstall(it) }

    private fun showInstall(s: app.focusfence.update.Installer.State) {
        val b = _binding ?: return
        val ctx = context ?: return
        val busy = app.focusfence.update.Installer.busy
        // Android doesn't always answer when its confirmation is closed or never shown, so waiting for it must not
        // hide the way to try again.
        val again = s is app.focusfence.update.Installer.State.Failed || s is app.focusfence.update.Installer.State.Confirming
        b.updateButton.visibility = if (busy) View.GONE else View.VISIBLE
        b.updateDismiss.visibility = if (busy) View.GONE else View.VISIBLE
        b.updateButton.setText(if (again) R.string.update_try_again else R.string.update_banner_action)
        b.updateProgress.visibility = if (busy) View.VISIBLE else View.GONE
        if (s is app.focusfence.update.Installer.State.Downloading && s.total > 0) {
            b.updateProgress.isIndeterminate = false
            b.updateProgress.setProgressCompat((s.done * 100 / s.total).toInt(), true)
        } else if (busy) b.updateProgress.isIndeterminate = true
        val text = app.focusfence.update.UpdateText.status(ctx, s)
        b.updateStatus.text = text
        b.updateStatus.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun refreshAttention() {
        val b = _binding ?: return
        val context = requireContext()
        val needsAccessibility = (
            BlocklistStore.rules(context).any { it.hasPathExceptions } ||
                BlockedAppsStore.get(context).isNotEmpty()
            ) && !UiUtil.isUrlFilterEnabled(context)
        b.accessibilityRow.visibility = if (needsAccessibility) View.VISIBLE else View.GONE

        val needsLists = app.focusfence.data.CategoryStore.waitingForDownload(context)
        b.listsRow.visibility = if (needsLists) View.VISIBLE else View.GONE

        val dataHeld = app.focusfence.monitor.Monitor.dataSaver(context) == "restricted"
        b.dataSaverRow.visibility = if (dataHeld) View.VISIBLE else View.GONE

        b.attentionTitle.setTextColor(StatusColors.warn(b.attentionTitle))
        b.attentionCard.visibility =
            if (needsAccessibility || needsLists || dataHeld) View.VISIBLE else View.GONE
    }

    private fun requestVpn() {
        val consentIntent = VpnService.prepare(requireContext())
        if (consentIntent != null) {
            UiUtil.explain(requireContext(), R.string.perm_vpn_title, getString(R.string.perm_vpn), onCancel = { _binding?.vpnSwitch?.isChecked = false }) {
                vpnConsentLauncher.launch(consentIntent)
            }
        } else {
            startVpn()
        }
    }

    private fun startVpn() {
        val context = requireContext()
        ContextCompat.startForegroundService(
            context,
            Intent(context, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_START),
        )
        binding.root.postDelayed({ refreshState() }, 300)
    }

    private fun stopVpn() {
        val context = requireContext()
        context.startService(
            Intent(context, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP),
        )
        binding.root.postDelayed({ refreshState() }, 300)
    }
}
