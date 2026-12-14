package app.focusfence.ui

import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import app.focusfence.AccountabilityActivity
import app.focusfence.AccountabilityFragment
import app.focusfence.PartnerReportActivity
import app.focusfence.R
import app.focusfence.dns.PartnerView
import app.focusfence.sync.SyncStore
import app.focusfence.sync.SyncWorker
import com.google.android.material.button.MaterialButton

/**
 * The whole app for someone who is only a partner (2026-12-13): the people they support, each with how their week
 * looks from the alerts this phone got, a tap to open the report, and a way in to the full app. No tabs, no setup.
 */
class PartnerHomeFragment : Fragment() {

    private lateinit var list: LinearLayout

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(24)) }
        return NestedScrollView(ctx).apply { addView(list) }
    }

    override fun onResume() {
        super.onResume()
        render()
        // Partners need updates too: the same check Home makes, shown as a tile here.
        app.focusfence.update.Updates.checkInBackground(requireContext(), opened = true) {
            activity?.runOnUiThread { if (isResumed) render() }
        }
    }

    private fun render() {
        val ctx = requireContext()
        list.removeAllViews()
        val seen = SyncStore.seen(ctx)
        val now = System.currentTimeMillis()

        list.addView(text(getString(if (seen.isEmpty()) R.string.ph_intro_none else R.string.ph_intro),
            com.google.android.material.R.style.TextAppearance_Material3_BodyMedium).apply { setPadding(dp(4), 0, dp(4), dp(12)) })

        if (app.focusfence.update.Updates.shouldAsk(ctx)) app.focusfence.update.UpdateAsk.show(list) {
            app.focusfence.update.Updates.checkInBackground(ctx, opened = true) {
                activity?.runOnUiThread { if (isResumed) render() }
            }
        }

        app.focusfence.update.Updates.pendingOffer(ctx)?.let { offer ->
            group(listOf(tile(getString(R.string.ph_update, offer.version), getString(R.string.ph_update_sub), StatusColors.good(list)) {
                startActivity(app.focusfence.update.UpdateActivity.intent(ctx, offer))
            }))
        }

        if (seen.isNotEmpty() && !SyncWorker.canNotify(ctx)) {
            group(listOf(tile(getString(R.string.acc_notify_off_title), getString(R.string.ph_notify_off), StatusColors.bad(list)) {
                startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }))
        }

        if (seen.isNotEmpty()) {
            list.addView(header(getString(R.string.ph_people)))
            group(seen.map { s ->
                val p = PartnerView.person(PartnerView.parseAlerts(s.alerts), now, s.reportKey.isNotEmpty(), s.linkGone)
                val (line, color) = when (p.state) {
                    PartnerView.State.CLEAR -> getString(R.string.ph_clear) to StatusColors.good(list)
                    PartnerView.State.LOOK -> resources.getQuantityString(R.plurals.ph_look, p.alertsThisWeek, p.alertsThisWeek) to StatusColors.warn(list)
                    PartnerView.State.OFF -> getString(R.string.ph_off, DateUtils.getRelativeTimeSpanString(p.offSince ?: now, now, DateUtils.MINUTE_IN_MILLIS)) to StatusColors.bad(list)
                    PartnerView.State.WAITING -> getString(R.string.seen_waiting_title, s.owner) to null
                    PartnerView.State.GONE -> getString(R.string.acc_watch_gone) to null
                }
                val sub = listOfNotNull(
                    p.latest?.takeIf { p.state == PartnerView.State.LOOK }?.let { getString(R.string.ph_latest, it) },
                    getString(R.string.ph_tap),
                ).joinToString("\n")
                tile(s.owner, line, color, sub) {
                    startActivity(Intent(ctx, PartnerReportActivity::class.java).putExtra(PartnerReportActivity.EXTRA_SEEN, s.id))
                }
            })
        }

        list.addView(MaterialButton(ctx).apply {
            setText(if (seen.isEmpty()) R.string.ph_join_first else R.string.ph_join)
            setOnClickListener { startActivity(Intent(ctx, AccountabilityActivity::class.java).putExtra(AccountabilityFragment.EXTRA_JOIN, true)) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })

        // A phone that protects itself shows how it's doing here too, and "Full app" brings its tabs back.
        val protecting = app.focusfence.vpn.DnsVpnService.isRunning || SyncStore.watchedItself(ctx)
        if (protecting) {
            val (word, color) = when (Health.overall(ctx)) {
                app.focusfence.dns.HomeStatus.Overall.PROTECTED -> getString(R.string.hero_on) to StatusColors.good(list)
                app.focusfence.dns.HomeStatus.Overall.CHECKS_BROKEN -> getString(R.string.hero_checks) to StatusColors.warn(list)
                app.focusfence.dns.HomeStatus.Overall.FILTER_PROBLEM -> getString(R.string.hero_problem) to StatusColors.warn(list)
                app.focusfence.dns.HomeStatus.Overall.OFF -> getString(R.string.hero_off) to StatusColors.bad(list)
            }
            list.addView(header(getString(R.string.ph_this_phone)))
            group(listOf(tile(getString(R.string.ph_this_phone), word, color, getString(R.string.ph_this_phone_sub)) {
                (activity as? app.focusfence.MainActivity)?.useFullApp()
            }))
        }
        list.addView(header(getString(R.string.ph_more)))
        val more = mutableListOf<View>()
        seen.firstOrNull { it.reportKey.isNotEmpty() && !it.linkGone }?.let { s ->
            more += tile(getString(R.string.ph_how_often), getString(R.string.ph_how_often_sub), null) {
                startActivity(Intent(ctx, PartnerReportActivity::class.java).putExtra(PartnerReportActivity.EXTRA_SEEN, s.id)
                    .putExtra(PartnerReportActivity.EXTRA_SETTINGS, true))
            }
        }
        more += tile(getString(if (protecting) R.string.ph_full_app else R.string.ph_full),
            getString(if (protecting) R.string.ph_full_app_sub else R.string.ph_full_sub), null) {
            (activity as? app.focusfence.MainActivity)?.useFullApp()
        }
        group(more)
    }

    private fun group(views: List<View>) {
        val g = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        views.forEach { g.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)) }
        list.addView(g, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        g.post { Tiles.group(g) }
    }

    private fun tile(title: String, line: String, color: Int?, sub: String? = null, onClick: () -> Unit): View =
        LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
            addView(text(title, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (color != null) addView(View(context).apply {
                    background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(color) }
                }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
                addView(text(line, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium).apply {
                    if (color != null) setTextColor(color)
                })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
            if (sub != null) addView(text(sub, com.google.android.material.R.style.TextAppearance_Material3_BodySmall).apply { setPadding(0, dp(4), 0, 0) })
            setOnClickListener { onClick() }
        }

    private fun header(s: String) = text(s, com.google.android.material.R.style.TextAppearance_Material3_TitleSmall).apply {
        setPadding(dp(4), dp(16), dp(4), dp(8))
    }

    private fun text(s: String, style: Int) = TextView(requireContext()).apply { text = s; setTextAppearance(style) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
