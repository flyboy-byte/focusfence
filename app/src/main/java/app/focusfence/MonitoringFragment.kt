package app.focusfence

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import app.focusfence.dns.GuardPolicy
import app.focusfence.data.MonitorSettings
import app.focusfence.data.StrictStore
import app.focusfence.databinding.ActivityMonitoringBinding
import app.focusfence.databinding.RowPrefBinding
import app.focusfence.databinding.RowPrefSwitchBinding
import app.focusfence.dns.CapturePolicy
import app.focusfence.monitor.ScreenCapture

/**
 * Experimental monitoring (screenshots + in-app text). Everything here is off by
 * default and, while on, shows the persistent capture indicator that cannot be
 * hidden — see [app.focusfence.monitor.CaptureIndicator]. Turning capture off,
 * or narrowing the watched apps is loosening and respects
 * strict mode.
 */
class MonitoringFragment : Fragment() {

    private lateinit var binding: ActivityMonitoringBinding

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = ActivityMonitoringBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // As a tab (the five-tab layout) MainActivity's toolbar is the title; as its own screen this one is.
        if (arguments?.getBoolean(ARG_TAB) == true) {
            (binding.toolbar.parent as View).visibility = View.GONE
        } else {
            (requireActivity() as AppCompatActivity).setSupportActionBar(binding.toolbar)
            (requireActivity() as AppCompatActivity).supportActionBar?.setDisplayHomeAsUpEnabled(true)
            binding.toolbar.setNavigationOnClickListener { requireActivity().finish() }
        }

        switchRow(binding.rowShots, R.string.monitor_shots,
            if (ScreenCapture.available) R.string.monitor_shots_hint else R.string.monitor_shots_unavailable)
        switchRow(binding.rowFasterOff, R.string.monitor_faster_off, R.string.monitor_faster_off_summary)
        switchRow(binding.rowFlag, R.string.monitor_ai, R.string.monitor_ai_hint)
        switchRow(binding.rowText, R.string.monitor_text, R.string.monitor_text_hint)
        binding.rowFrequency.prefTitle.setText(R.string.monitor_how_often)
        binding.rowFrequency.root.setOnClickListener { chooseFrequency() }
        binding.rowWatched.prefTitle.setText(R.string.monitor_watched_title)
        binding.rowWatched.root.setOnClickListener { UiUtil.chooseWatchScope(requireContext()) { bind() } }
        indent(binding.rowFrequency.root)
        indent(binding.rowFasterOff.root)
        indent(binding.rowFlag.root)
        for (g in listOf(binding.groupShots, binding.groupText, binding.groupWatched)) app.focusfence.ui.Tiles.group(g)

        binding.rowShots.prefSwitch.setOnCheckedChangeListener { _, on ->
            if (!on) {
                bind()
                UiUtil.guard(requireContext(), GuardPolicy.Action.DISABLE_CAPTURE) { MonitorSettings.setScreenshots(requireContext(), false); bind() }
            } else {
                MonitorSettings.setScreenshots(requireContext(), true)
                bind()
            }
        }
        // Turning it off loosens the checks, so it asks like the other screenshot switches.
        binding.rowFasterOff.prefSwitch.setOnCheckedChangeListener { _, on ->
            if (!on) {
                bind()
                UiUtil.guard(requireContext(), GuardPolicy.Action.DISABLE_CAPTURE) { MonitorSettings.setFasterWhenFilterOff(requireContext(), false); bind() }
            } else {
                MonitorSettings.setFasterWhenFilterOff(requireContext(), true)
            }
        }
        binding.rowFlag.prefSwitch.setOnCheckedChangeListener { _, on ->
            if (!on) {
                bind()
                UiUtil.guard(requireContext(), GuardPolicy.Action.DISABLE_CAPTURE) { MonitorSettings.setAi(requireContext(), false); bind() }
            } else {
                MonitorSettings.setAi(requireContext(), true)
            }
        }
        binding.rowText.prefSwitch.setOnCheckedChangeListener { _, on ->
            if (!on) {
                bind()
                UiUtil.guard(requireContext(), GuardPolicy.Action.DISABLE_CAPTURE) { MonitorSettings.setText(requireContext(), false); bind() }
            } else {
                MonitorSettings.setText(requireContext(), true)
            }
        }
        binding.reviewButton.setOnClickListener {
            startActivity(android.content.Intent(requireContext(), ReviewActivity::class.java))
        }
        // What was captured and why lives in the logs; reachable from here as well as Settings → Advanced.
        binding.logsButton.setOnClickListener {
            startActivity(android.content.Intent(requireContext(), DiagnosticsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        statusTicker.run()
        bind()
    }

    override fun onPause() {
        statusHandler.removeCallbacks(statusTicker)
        super.onPause()
    }

    // Captures land every minute or two; refresh the status while the screen is open.
    private val statusHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val statusTicker = object : Runnable {
        override fun run() {
            bindCaptureStatus()
            statusHandler.postDelayed(this, 10_000)
        }
    }

    private fun bindCaptureStatus() {
        val snap = app.focusfence.data.CaptureStats.snapshot(requireContext())
        val status = app.focusfence.dns.CaptureStatus.describe(
            app.focusfence.dns.CaptureStatus.Inputs(
                screenshotsOn = MonitorSettings.screenshotsEnabled(requireContext()),
                supported = ScreenCapture.available,
                accessibilityOn = app.focusfence.monitor.Monitor.a11yConnected,
                watchAll = MonitorSettings.watchMode(requireContext()) == app.focusfence.dns.WatchScope.Mode.ALL,
                watchedApps = MonitorSettings.watchedApps(requireContext()).size,
                aiOn = MonitorSettings.aiEnabled(requireContext()),
                lastShotAt = snap.lastAt,
                lastPkg = snap.lastPkg?.let { pkg ->
                    runCatching { requireContext().packageManager.getApplicationLabel(requireContext().packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
                },
                lastLabel = snap.lastLabel,
                lastScore = snap.lastScore,
                lastFlagged = snap.lastFlagged,
                taken = snap.taken,
                flagged = snap.flagged,
                failed = snap.failed,
                aiLoadFailed = snap.aiLoadFailed,
                verifierFailed = app.focusfence.data.CaptureStats.verifierFailed(requireContext()) == true,
                blindApp = app.focusfence.data.CaptureStats.blindPkg(requireContext(), System.currentTimeMillis())
                    ?.let { app.focusfence.UiUtil.appLabel(requireContext(), it) },
            ),
            System.currentTimeMillis(),
        ) { t -> android.text.format.DateUtils.getRelativeTimeSpanString(t).toString() }
        binding.captureStatus.text = status.text
        val ctx = requireContext()
        val ago = { t: Long -> android.text.format.DateUtils.getRelativeTimeSpanString(t).toString() }
        val (textAt, textPkg) = app.focusfence.data.CaptureStats.lastText(ctx)
        val extra = listOfNotNull(
            app.focusfence.dns.CaptureStatus.words(
                MonitorSettings.textEnabled(ctx), app.focusfence.monitor.Monitor.a11yConnected, textAt,
                textPkg?.let { app.focusfence.UiUtil.appLabel(ctx, it) }, ago,
            ),
            app.focusfence.dns.CaptureStatus.secondOpinion(
                MonitorSettings.screenshotsEnabled(ctx) && ScreenCapture.available, MonitorSettings.aiEnabled(ctx),
                app.focusfence.data.CaptureStats.verifierFailed(ctx),
            ),
        ).joinToString("\n")
        binding.checkLines.text = extra
        binding.checkLines.visibility = if (extra.isEmpty()) View.GONE else View.VISIBLE
        fun attr(a: Int) = com.google.android.material.color.MaterialColors.getColor(binding.statusCard, a)
        val sc = app.focusfence.ui.StatusColors
        val v = binding.statusCard
        val level = status.level
        binding.statusHeadline.setText(
            when (level) {
                app.focusfence.dns.CaptureStatus.Level.WORKING -> R.string.monitor_head_working
                app.focusfence.dns.CaptureStatus.Level.WARNING -> R.string.monitor_head_warning
                app.focusfence.dns.CaptureStatus.Level.WAITING -> R.string.monitor_head_waiting
                app.focusfence.dns.CaptureStatus.Level.OFF -> R.string.monitor_head_off
                app.focusfence.dns.CaptureStatus.Level.BLOCKED -> R.string.monitor_head_blocked
            }
        )
        // Theme primary while working or ready; error when it needs you; plain surface when off.
        val good = level == app.focusfence.dns.CaptureStatus.Level.WORKING || level == app.focusfence.dns.CaptureStatus.Level.WAITING
        val bad = level == app.focusfence.dns.CaptureStatus.Level.WARNING || level == app.focusfence.dns.CaptureStatus.Level.BLOCKED
        val container = when {
            good -> sc.goodContainer(v)
            bad -> attr(com.google.android.material.R.attr.colorErrorContainer)
            else -> attr(com.google.android.material.R.attr.colorSurfaceContainerHigh)
        }
        val fg = when {
            good -> sc.onGoodContainer(v)
            bad -> attr(com.google.android.material.R.attr.colorOnErrorContainer)
            else -> attr(com.google.android.material.R.attr.colorOnSurface)
        }
        val muted = if (good) sc.goodContainerMuted(v) else fg
        binding.statusCard.setCardBackgroundColor(container)
        binding.statusHeadline.setTextColor(if (good) sc.onGoodContainer(v) else fg)
        binding.captureStatus.setTextColor(fg)
        binding.checkLines.setTextColor(fg)
        binding.reviewHint.setTextColor(muted)
        val nf = java.text.NumberFormat.getIntegerInstance()
        binding.statusCounts.visibility = if (snap.taken > 0) View.VISIBLE else View.GONE
        binding.statusCounts.text = getString(R.string.monitor_counts, nf.format(snap.taken), nf.format(snap.flagged))
        binding.statusCounts.setTextColor(muted)
    }


    private fun bind() {
        val toReview = app.focusfence.data.ReviewStore.count(requireContext())
        binding.reviewButton.text = if (toReview > 0) getString(R.string.review_button, toReview) else getString(R.string.review_button_none)
        val ctx = requireContext()
        val shots = MonitorSettings.screenshotsEnabled(ctx) && ScreenCapture.available
        // The switches show what's stored, also while a guard is asking before turning one off.
        binding.rowShots.prefSwitch.isChecked = shots
        enable(binding.rowShots.root, binding.rowShots.prefSwitch, ScreenCapture.available)
        binding.rowFlag.prefSwitch.isChecked = MonitorSettings.aiEnabled(ctx) && ScreenCapture.available
        enable(binding.rowFlag.root, binding.rowFlag.prefSwitch, shots)
        enable(binding.rowFrequency.root, null, shots)
        binding.rowFrequency.prefSummary.setText(levelLabel(MonitorSettings.level(ctx)))
        binding.rowFrequency.prefSummary.visibility = View.VISIBLE
        binding.rowFasterOff.prefSwitch.isChecked = MonitorSettings.fasterWhenFilterOff(ctx)
        enable(binding.rowFasterOff.root, binding.rowFasterOff.prefSwitch, shots)
        binding.rowText.prefSwitch.isChecked = MonitorSettings.textEnabled(ctx)
        val pm = ctx.packageManager
        fun name(pkg: String) = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        binding.rowWatched.prefSummary.text = app.focusfence.dns.WatchScope.describe(
            MonitorSettings.watchMode(ctx), MonitorSettings.watchedApps(ctx).map(::name), MonitorSettings.excludedApps(ctx).map(::name),
        ).replaceFirstChar { it.uppercase() }
        binding.rowWatched.prefSummary.visibility = View.VISIBLE
    }

    private fun switchRow(r: RowPrefSwitchBinding, title: Int, summary: Int) {
        r.prefTitle.setText(title)
        r.prefSummary.setText(summary)
        r.prefSummary.visibility = View.VISIBLE
        r.root.setOnClickListener { r.prefSwitch.toggle() }
    }

    /** A disabled row takes no taps, so the switch inside it can't be flipped from outside. */
    private fun enable(row: View, switch: View?, on: Boolean) {
        row.isEnabled = on
        switch?.isEnabled = on
        row.alpha = if (on) 1f else 0.5f
    }

    /** Sets a row in under the Screenshots switch it belongs to. */
    private fun indent(row: View) {
        val extra = (16 * resources.displayMetrics.density).toInt()
        row.setPaddingRelative(row.paddingStart + extra, row.paddingTop, row.paddingEnd, row.paddingBottom)
    }

    private fun chooseFrequency() {
        val levels = CapturePolicy.Level.values()
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.monitor_level)
            .setSingleChoiceItems(
                levels.map { getString(levelLabel(it)) }.toTypedArray(),
                levels.indexOf(MonitorSettings.level(requireContext())),
            ) { dialog, which ->
                MonitorSettings.setLevel(requireContext(), levels[which])
                bind()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun levelLabel(l: CapturePolicy.Level) = when (l) {
        CapturePolicy.Level.LOW -> R.string.monitor_level_low
        CapturePolicy.Level.STANDARD -> R.string.monitor_level_standard
        CapturePolicy.Level.HIGH -> R.string.monitor_level_high
        CapturePolicy.Level.VERY_HIGH -> R.string.monitor_level_very_high
    }

    companion object {
        const val ARG_TAB = "tab"
        fun asTab() = MonitoringFragment().apply { arguments = Bundle().apply { putBoolean(ARG_TAB, true) } }
    }
}
