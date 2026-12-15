package app.focusfence

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import app.focusfence.data.BlocklistStore
import app.focusfence.databinding.ActivityPartnerScreenBinding
import app.focusfence.dns.InviteLink
import app.focusfence.dns.PhoneMove
import app.focusfence.sync.Accountability
import app.focusfence.sync.PhoneMover
import app.focusfence.sync.SyncStore
import app.focusfence.ui.PartnerBoard
import com.google.android.material.R as M
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Moving to a new phone (plan 28): [OLD] shows the code and confirms, [NEW] enters it or gets one for a partner, [APPROVE]
 * is a partner typing that code. One step on screen at a time; each asks the server every few seconds while it waits.
 * Callers put [OLD] behind the LEAVE_SERVER guard.
 */
class PhoneMoveActivity : AppCompatActivity() {
    companion object {
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_LINK = "link"
        const val OLD = "old"
        const val NEW = "new"
        const val APPROVE = "approve"
        private const val POLL_MS = 4_000L

        fun intent(ctx: Context, mode: String, link: String? = null): Intent =
            Intent(ctx, PhoneMoveActivity::class.java).putExtra(EXTRA_MODE, mode).putExtra(EXTRA_LINK, link)
    }

    private lateinit var board: PartnerBoard
    private lateinit var page: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var offer: PhoneMover.Offer? = null
    /** What to ask while this screen is open; null when nothing is being waited for. */
    private var poll: (() -> Unit)? = null
    private val tick = object : Runnable { override fun run() { poll?.invoke(); handler.postDelayed(this, POLL_MS) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityPartnerScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = ""
        binding.toolbar.setNavigationOnClickListener { finish() }
        board = PartnerBoard(this, System.currentTimeMillis())
        page = board.column().apply { setPadding(board.dp(16), 0, board.dp(16), board.dp(32)) }
        binding.partnerScreen.addView(NestedScrollView(this).apply { addView(page) })
        when (intent.getStringExtra(EXTRA_MODE)) {
            OLD -> makeOffer()
            APPROVE -> approvePick()
            else -> {
                val link = intent.getStringExtra(EXTRA_LINK)?.let(PhoneMove::parseLink)
                if (link != null) enterCode(link.second, link.first) else if (PhoneMover.pending(this) != null) newWaiting() else choose()
            }
        }
    }

    override fun onResume() { super.onResume(); handler.post(tick) }
    override fun onPause() { handler.removeCallbacksAndMessages(null); super.onPause() }

    // ---- the old phone ------------------------------------------------------------

    private fun makeOffer() {
        screen(R.string.mv_old_title, getString(R.string.mv_loading))
        val ctx = applicationContext
        work({ PhoneMover.offer(ctx) }, { o -> offer = o; showOffer(o) }) { e -> failed(R.string.mv_old_title, e) { makeOffer() } }
    }

    private fun showOffer(o: PhoneMover.Offer) {
        screen(R.string.mv_old_title, getString(R.string.mv_old_how))
        GroupUi.qr(o.qrUrl)?.let { bmp ->
            page.addView(ImageView(this).apply { setImageBitmap(bmp); contentDescription = getString(R.string.acc_qr_desc) },
                LinearLayout.LayoutParams(board.dp(220), board.dp(220)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = board.dp(16) })
        }
        big(InviteLink.showCode(o.code))
        small(getString(R.string.mv_old_meta, SyncStore.serverUrl(this).removePrefix("https://")), center = true)
        val ctx = applicationContext
        waitFor({ PhoneMover.claim(ctx, o.moveId) }, { e -> failed(R.string.mv_old_title, e) { makeOffer() } }) { c ->
            if (c.state == PhoneMove.CLAIMED) askToMove(o, c)
        }
    }

    private fun askToMove(o: PhoneMover.Offer, c: PhoneMover.Claim) {
        screen(getString(R.string.mv_confirm_title, c.label), getString(R.string.mv_confirm_digits))
        big(PhoneMove.digits(o.moveId, c.newSpki, c.listSpki))
        body(getString(R.string.mv_confirm_what))
        val ctx = applicationContext
        var go: View? = null
        go = button(getString(R.string.mv_confirm_yes), strong = true) {
            go?.isEnabled = false
            work({ PhoneMover.confirm(ctx, o.moveId, c) }, {
                screen(getString(R.string.mv_moved_title, c.label), getString(R.string.mv_moved_body))
                button(getString(R.string.acc_done), strong = true) { finish() }
            }) { e -> failed(R.string.mv_old_title, e) { makeOffer() } }
        }
        button(getString(android.R.string.cancel), strong = false) { finish() }
    }

    // ---- the new phone --------------------------------------------------------------

    private fun choose() {
        screen(R.string.mv_new_title, getString(R.string.mv_new_intro))
        button(getString(R.string.mv_have_old), strong = true) { enterCode("", "") }
        button(getString(R.string.mv_old_gone), strong = false) { lostStart() }
        small(getString(R.string.mv_new_note))
    }

    private fun enterCode(code: String, server: String) {
        screen(R.string.mv_have_old, getString(R.string.mv_code_how))
        val c = field(R.string.mv_code, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS,
            if (code.isEmpty()) "" else InviteLink.showCode(code))
        val s = field(R.string.mv_server, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            server.ifEmpty { SyncStore.serverUrl(this) }.removePrefix("https://"))
        submit(R.string.mv_continue, c) {
            val typed = c.editText?.text.toString()
            // A pasted link carries its own server.
            val link = PhoneMove.parseLink(typed)
            val bare = InviteLink.normalizeCode(link?.second ?: typed)
            check(bare.length == 8) { getString(R.string.mv_code_short) }
            (link?.first ?: s.editText?.text.toString()) to bare
        }
        button(getString(R.string.acc_scan_qr), strong = false) {
            // The camera app opens the code's page, whose button comes back here: no camera permission.
            runCatching { startActivity(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
        }
    }

    private fun lostStart() {
        screen(R.string.mv_old_gone, getString(R.string.mv_lost_how))
        val s = field(R.string.mv_server, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, SyncStore.serverUrl(this).removePrefix("https://"))
        submit(R.string.mv_get_code, s) { s.editText?.text.toString() to "" }
    }

    /** One button that starts a move with what [read] returns (server to code); problems show under [box]. */
    private fun submit(label: Int, box: TextInputLayout, read: () -> Pair<String, String>) {
        val ctx = applicationContext
        var go: View? = null
        go = button(getString(label), strong = true) {
            box.error = null
            val (server, code) = runCatching(read).getOrElse { box.error = it.message; return@button }
            go?.isEnabled = false
            work({ PhoneMover.start(ctx, server, code) }, { newWaiting() }) { e -> go?.isEnabled = true; box.error = Accountability.friendly(e) }
        }
    }

    private fun newWaiting() {
        val p = PhoneMover.pending(this) ?: return choose()
        val waits = p.state == PhoneMove.WAITING
        when {
            waits -> screen(getString(R.string.mv_approved_title, p.by), getString(R.string.mv_approved_wait, DateUtils.formatDateTime(this, p.byMs, DateUtils.FORMAT_SHOW_TIME)))
            p.lost -> {
                screen(R.string.mv_lost_title, getString(R.string.mv_lost_tell))
                big(InviteLink.showCode(p.code))
                small(getString(R.string.mv_lost_meta))
            }
            else -> {
                screen(R.string.mv_check_title, getString(R.string.mv_check_body))
                big(PhoneMover.digits(p))
            }
        }
        button(getString(android.R.string.cancel), strong = false) { PhoneMover.cancel(this); choose() }
        val ctx = applicationContext
        waitFor({ PhoneMover.poll(ctx) }, { e -> if (PhoneMover.pending(ctx) == null) failed(R.string.mv_new_title, e) { choose() } }) { state ->
            when (state) {
                PhoneMove.DONE, null -> arrived()
                PhoneMove.STOPPED -> { screen(R.string.mv_stopped_title, getString(R.string.mv_stopped_body)); button(getString(R.string.acc_done), true) { finish() } }
                p.state -> Unit
                else -> newWaiting()
            }
        }
    }

    private fun arrived() {
        if (SyncStore.deviceId(this) == null) return choose()
        screen(R.string.mv_arrived_title, getString(R.string.mv_arrived_body))
        // Nobody follows this phone and it follows others: it's a partner's, so it needs no setup of its own.
        val partnerOnly = SyncStore.partnerCount(this) == 0 && SyncStore.seen(this).isNotEmpty() && !app.focusfence.vpn.DnsVpnService.isRunning
        button(getString(if (partnerOnly) R.string.acc_done else R.string.mv_set_up), strong = true) {
            if (partnerOnly) {
                BlocklistStore.prefs(this).edit().putBoolean(MainActivity.KEY_SUPPORT_ONLY, true).putBoolean(OnboardingActivity.KEY_ONBOARDED, true).apply()
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            } else startActivity(Intent(this, SetupActivity::class.java))
            finish()
        }
    }

    // ---- a partner approves -----------------------------------------------------------

    private fun approvePick() {
        val people = SyncStore.seen(this).filter { !it.linkGone && it.reportKey.isNotEmpty() }
        if (people.size == 1) return approveCode(people[0])
        screen(R.string.mv_who_title, getString(if (people.isEmpty()) R.string.mv_who_none else R.string.mv_who_body))
        if (people.isNotEmpty()) page.addView(board.group(people.map { s -> board.tile(s.owner, s.group.ifEmpty { null }) { approveCode(s) } }),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = board.dp(16) })
    }

    private fun approveCode(s: SyncStore.Seen) {
        screen(getString(R.string.mv_approve_title, s.owner), getString(R.string.mv_approve_how, s.owner))
        val c = field(R.string.mv_code, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, "")
        var go: View? = null
        go = button(getString(R.string.mv_continue), strong = true) {
            c.error = null
            val code = c.editText?.text.toString()
            if (InviteLink.normalizeCode(code).length != 8) { c.error = getString(R.string.mv_code_short); return@button }
            go?.isEnabled = false
            work({ PhoneMover.check(s, code) }, { approveSure(s, it) }) { e -> go?.isEnabled = true; c.error = Accountability.friendly(e) }
        }
    }

    private fun approveSure(s: SyncStore.Seen, c: PhoneMover.Checked) {
        screen(getString(R.string.mv_sure_title, c.label), getString(R.string.mv_sure_body, s.owner, DateUtils.getRelativeTimeSpanString(c.lastSeenMs)) +
            if (c.waits) " " + getString(R.string.mv_sure_waits) else "")
        var go: View? = null
        go = button(getString(R.string.mv_approve_yes), strong = true) {
            go?.isEnabled = false
            work({ PhoneMover.approve(s, c) }, { now ->
                screen(R.string.mv_approve_done, getString(if (now) R.string.mv_approve_now else R.string.mv_approve_hour))
                button(getString(R.string.acc_done), strong = true) { finish() }
            }) { e -> failed(R.string.mv_who_title, e) { approveCode(s) } }
        }
        button(getString(android.R.string.cancel), strong = false) { finish() }
    }

    // ---- pieces --------------------------------------------------------------------

    private fun <T> work(job: () -> T, done: (T) -> Unit, fail: (Throwable) -> Unit) {
        Thread {
            val r = runCatching(job)
            runOnUiThread { if (!isFinishing && !isDestroyed) r.onSuccess(done).onFailure(fail) }
        }.start()
    }

    /** Asks with [job] every few seconds until another screen replaces this one. A network problem is just asked again. */
    private fun <T> waitFor(job: () -> T, fail: (Throwable) -> Unit, got: (T) -> Unit) {
        var busy = false
        lateinit var me: () -> Unit
        me = {
            if (!busy) {
                busy = true
                work(job, { v -> busy = false; if (poll === me) got(v) }) { e -> busy = false; if (poll === me && e !is java.io.IOException) fail(e) }
            }
        }
        poll = me
    }

    private fun screen(title: Int, text: String) = screen(getString(title), text)

    private fun screen(title: String, text: String) {
        poll = null
        page.removeAllViews()
        page.addView(board.text(title, M.attr.textAppearanceHeadlineMedium).apply { ViewCompat.setAccessibilityHeading(this, true) })
        body(text)
    }

    private fun failed(title: Int, e: Throwable, again: () -> Unit) {
        screen(title, Accountability.friendly(e))
        button(getString(R.string.mv_again), strong = true, onClick = again)
    }

    private fun body(text: String) = page.addView(board.text(text, M.attr.textAppearanceBodyLarge).apply { setPadding(0, board.dp(8), 0, board.dp(8)) })

    private fun small(text: String, center: Boolean = false) = page.addView(board.text(text, M.attr.textAppearanceBodySmall).apply {
        setPadding(0, board.dp(8), 0, 0); if (center) gravity = Gravity.CENTER
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    private fun big(text: String) = page.addView(board.text(text, M.attr.textAppearanceDisplaySmall).apply {
        gravity = Gravity.CENTER
        letterSpacing = 0.12f
        setPadding(0, board.dp(16), 0, board.dp(8))
        // Read out one by one, not as a number.
        contentDescription = text.toList().joinToString(" ")
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    private fun button(label: String, strong: Boolean, onClick: () -> Unit): View = board.wide(label, strong, onClick).also {
        page.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = board.dp(12) })
    }

    private fun field(hint: Int, type: Int, value: String): TextInputLayout {
        val layout = TextInputLayout(this, null, M.attr.textInputOutlinedStyle)
        layout.hint = getString(hint)
        layout.addView(TextInputEditText(layout.context).apply {
            inputType = type; isSingleLine = true; setText(value); importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        })
        page.addView(layout, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = board.dp(10) })
        return layout
    }
}
