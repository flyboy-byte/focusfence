package app.focusfence.ui

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import app.focusfence.MainActivity
import app.focusfence.PartnerReportActivity
import app.focusfence.PartnerPersonActivity
import app.focusfence.R
import app.focusfence.dns.HomeStatus
import app.focusfence.dns.PartnerView
import app.focusfence.dns.Replies
import app.focusfence.sync.PartnerReads
import app.focusfence.sync.Sync
import app.focusfence.sync.SyncStore
import app.focusfence.sync.SyncWorker
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The whole app for someone who is only a partner (2026-12-13; redrawn 2026-12-15, plan 29 A): the people they support
 * and nothing else. With one person it's that person's page. [ARG_SEEN] shows one person ([PartnerPersonActivity]).
 * Joining is the + at the top; everything else is behind the settings icon.
 */
class PartnerHomeFragment : Fragment(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var list: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { render(); handler.postDelayed(this, 60_000) } }
    private val redraw = Runnable { if (isResumed) render() }
    private var form: JoinForm? = null
    private var openedAt = 0L
    /** A report read that's under way or failed this visit, so a redraw doesn't ask again. */
    private val asked = HashSet<String>()
    private val only: String? get() = arguments?.getString(ARG_SEEN)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; val d = resources.displayMetrics.density; setPadding((16 * d).toInt(), (4 * d).toInt(), (16 * d).toInt(), (28 * d).toInt()) }
        return NestedScrollView(ctx).apply { addView(list) }
    }

    override fun onResume() {
        super.onResume()
        val ctx = requireContext()
        asked.clear()
        openedAt = System.currentTimeMillis()
        handler.postDelayed(redraw, CHECKING_MS + 100)
        SyncStore.prefs(ctx).registerOnSharedPreferenceChangeListener(this)
        // Read their alerts now: what's on screen should be minutes old, not from the last background run.
        Sync.kick(ctx)
        tick.run()
        // Partners need updates too: the same check Home makes, shown as a tile here.
        if (only == null) app.focusfence.update.Updates.checkInBackground(ctx, opened = true) { activity?.runOnUiThread(redraw) }
    }

    override fun onPause() {
        handler.removeCallbacksAndMessages(null)
        SyncStore.prefs(requireContext()).unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        handler.postDelayed(redraw, 150)
    }

    private fun person(s: SyncStore.Seen, now: Long) = PartnerView.person(PartnerView.Input(s.owner, PartnerView.parseAlerts(s.alerts),
        s.reportKey.isNotEmpty(), s.linkGone, s.addedMs, s.lastFetchMs, s.online, s.lastSeenMs), now, java.time.ZoneId.systemDefault())

    private fun render() {
        val ctx = context ?: return
        val now = System.currentTimeMillis()
        val seen = SyncStore.seen(ctx).let { all -> only?.let { id -> all.filter { it.id == id } } ?: all }
        if (only != null && seen.isEmpty()) { activity?.finish(); return }
        val board = PartnerBoard(ctx, now, checking = now - openedAt in 0 until CHECKING_MS)
        val focused = list.findFocus() // the join form keeps its own focus and text across redraws
        if (seen.isEmpty() && form != null && focused != null) return
        list.removeAllViews()
        title(if (seen.size == 1) seen[0].owner else getString(R.string.ph_people))

        if (only == null) with(board) {
            if (app.focusfence.update.Updates.shouldAsk(ctx)) app.focusfence.update.UpdateAsk.show(list) {
                app.focusfence.update.Updates.checkInBackground(ctx, opened = true) { activity?.runOnUiThread(redraw) }
            }
            app.focusfence.update.Updates.pendingOffer(ctx)?.let { offer ->
                list.add(group(listOf(tile(getString(R.string.ph_update, offer.version), getString(R.string.ph_update_sub), Mark.OK) {
                    startActivity(app.focusfence.update.UpdateActivity.intent(ctx, offer))
                })), 4)
            }
            if (seen.isNotEmpty() && !SyncWorker.canNotify(ctx)) {
                list.add(group(listOf(tile(getString(R.string.acc_notify_off_title), getString(R.string.ph_notify_off), Mark.OFF) { notificationSettings() })), 4)
            }
        }

        val act = PartnerBoard.Actions(
            report = { i -> open(seen[i], PartnerReportActivity::class.java) },
            person = { i -> open(seen[i], PartnerPersonActivity::class.java) },
            reply = { i, kind, about -> reply(seen[i], kind, about) },
        )
        when (seen.size) {
            0 -> {
                val f = form ?: JoinForm(requireActivity() as AppCompatActivity, null) { form = null; handler.post(redraw) }.also { form = it }
                (f.view.parent as? ViewGroup)?.removeView(f.view)
                list.addView(f.view)
            }
            1 -> {
                val s = seen[0]
                val report = PartnerReads.cached(s.id)
                board.one(list, person(s, now), report?.goals.orEmpty(), report?.checks?.contains("filter"), act)
                read(s)
            }
            else -> board.everyone(list, seen.map { person(it, now) }, act)
        }
        if (only == null) thisPhone(board)
    }

    /** A phone that protects itself shows how it's doing here too; a tap brings its tabs back. */
    private fun thisPhone(board: PartnerBoard) {
        val ctx = requireContext()
        if (!app.focusfence.vpn.DnsVpnService.isRunning && !SyncStore.watchedItself(ctx)) return
        val (word, mark) = when (Health.overall(ctx)) {
            HomeStatus.Overall.PROTECTED -> R.string.hero_on to Mark.OK
            HomeStatus.Overall.PAUSED -> R.string.hero_paused to Mark.LOOK
            HomeStatus.Overall.CHECKS_BROKEN -> R.string.hero_checks to Mark.LOOK
            HomeStatus.Overall.FILTER_PROBLEM -> R.string.hero_problem to Mark.LOOK
            HomeStatus.Overall.OFF -> R.string.hero_off to Mark.OFF
        }
        with(board) {
            list.add(header(getString(R.string.ph_this_phone)), 12)
            list.add(group(listOf(tile(getString(word), getString(R.string.ph_this_phone_sub), mark) { (activity as? MainActivity)?.useFullApp() })), 0)
        }
    }

    /** Their goals come out of the sealed report, opened on this phone; asked for once a visit. */
    private fun read(s: SyncStore.Seen) {
        if (s.reportKey.isEmpty() || s.linkGone || !asked.add(s.id)) return
        val before = PartnerReads.cached(s.id)
        Thread {
            val r = runCatching { PartnerReads.report(s, System.currentTimeMillis()) }.getOrNull()
            if (r != null && r !== before) activity?.runOnUiThread(redraw)
        }.start()
    }

    private fun open(s: SyncStore.Seen, screen: Class<*>) = startActivity(Intent(requireContext(), screen).putExtra(PartnerReportActivity.EXTRA_SEEN, s.id))

    /** It reaches a person and can't be taken back, so a tap asks first. */
    private fun reply(s: SyncStore.Seen, kind: Replies.Kind, about: String) {
        val ctx = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.ph_send_title, s.owner))
            .setMessage(getString(R.string.ph_send_body, kind.label))
            .setPositiveButton(R.string.ph_send) { _, _ ->
                val failed = getString(R.string.ph_send_failed)
                Thread {
                    val problem = PartnerReads.reply(s, kind, about, failed)
                    Handler(Looper.getMainLooper()).post { Toast.makeText(ctx, problem ?: ctx.getString(R.string.ph_sent, s.owner), Toast.LENGTH_LONG).show() }
                }.start()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun title(t: String) { (activity as? AppCompatActivity)?.supportActionBar?.title = t }

    private fun notificationSettings() = startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, requireContext().packageName))

    /** The settings icon: how often you're told about each person, a test alert, and the way to the full app. */
    fun showSettings() {
        val ctx = requireContext()
        val sheet = BottomSheetDialog(ctx)
        val board = PartnerBoard(sheet.context, System.currentTimeMillis())
        val rows = ArrayList<View>()
        val ready = SyncStore.seen(ctx).filter { it.reportKey.isNotEmpty() && !it.linkGone }
        for (s in ready) rows += board.tile(if (ready.size == 1) getString(R.string.ph_how_often) else getString(R.string.ph_how_often_about, s.owner),
            getString(R.string.ph_how_often_sub).takeIf { s === ready.first() }) {
            sheet.dismiss()
            startActivity(Intent(ctx, PartnerReportActivity::class.java).putExtra(PartnerReportActivity.EXTRA_SEEN, s.id).putExtra(PartnerReportActivity.EXTRA_SETTINGS, true))
        }
        if (ready.isNotEmpty()) rows += board.tile(getString(R.string.ph_test), getString(R.string.ph_test_sub)) {
            sheet.dismiss()
            if (SyncWorker.canNotify(ctx)) SyncWorker.testAlert(ctx) else notificationSettings()
        }
        if (ready.isNotEmpty()) rows += board.tile(getString(R.string.mv_approve_entry), getString(R.string.mv_approve_entry_sub)) {
            sheet.dismiss()
            startActivity(app.focusfence.PhoneMoveActivity.intent(ctx, app.focusfence.PhoneMoveActivity.APPROVE))
        }
        if (SyncStore.deviceId(ctx) != null) rows += board.tile(getString(R.string.mv_old_entry), getString(R.string.mv_old_entry_sub)) {
            sheet.dismiss()
            app.focusfence.UiUtil.guard(ctx, app.focusfence.dns.GuardPolicy.Action.LEAVE_SERVER) {
                startActivity(app.focusfence.PhoneMoveActivity.intent(ctx, app.focusfence.PhoneMoveActivity.OLD))
            }
        }
        val protecting = app.focusfence.vpn.DnsVpnService.isRunning || SyncStore.watchedItself(ctx)
        rows += board.tile(getString(if (protecting) R.string.ph_full_app else R.string.ph_full), getString(if (protecting) R.string.ph_full_app_sub else R.string.ph_full_sub)) {
            sheet.dismiss()
            (activity as? MainActivity)?.useFullApp()
        }
        sheet.setContentView(NestedScrollView(sheet.context).apply {
            addView(board.column().apply {
                setPadding(board.dp(16), board.dp(24), board.dp(16), board.dp(24))
                addView(board.group(rows))
            })
        })
        sheet.show()
    }

    companion object {
        const val ARG_SEEN = "seen"
        private const val CHECKING_MS = 15_000L
        fun person(id: String) = PartnerHomeFragment().apply { arguments = Bundle().apply { putString(ARG_SEEN, id) } }
    }
}
