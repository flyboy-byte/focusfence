package app.focusfence

import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import app.focusfence.databinding.ActivityAccountabilityBinding
import app.focusfence.dns.GuardPolicy
import app.focusfence.sync.Accountability
import app.focusfence.sync.SyncStore
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

/**
 * Who can see this phone's report, and whose reports this user sees (plan 13: one kind of partner, a person with
 * devices). Adding a partner is an invite (a code, its QR code, or an email); removing one goes through the friction
 * guard, is logged, and the removed partner is told.
 */
class AccountabilityFragment : Fragment() {

    private lateinit var binding: ActivityAccountabilityBinding
    private val io = Executors.newSingleThreadExecutor()
    private var partners: Accountability.Partners? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        binding = ActivityAccountabilityBinding.inflate(inflater, container, false)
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

        binding.serverInput.setText(SyncStore.serverUrl(requireContext()))
        binding.enrollInput.setText(SyncStore.enrollCode(requireContext()))
        binding.serverSave.setOnClickListener {
            // Once connected, the server fields fold away behind "Change server": set once, rarely touched.
            if (!editingServer && SyncStore.deviceId(requireContext()) != null) { editingServer = true; bindServer(); return@setOnClickListener }
            // No server yet: the first tap only shows the fields.
            if (freshStart()) { editingServer = true; bindServer(); return@setOnClickListener }
            // A phone that only reads others' reports isn't watched itself; this opens the fields to make it watched too.
            if (!editingServer && partnerOnly()) {
                if (binding.serverInput.text.isNullOrBlank()) binding.serverInput.setText(SyncStore.seen(requireContext()).first().server)
                editingServer = true; bindServer(); return@setOnClickListener
            }
            val url = binding.serverInput.text?.toString().orEmpty().trim().trimEnd('/')
            val code = binding.enrollInput.text?.toString().orEmpty().trim()
            val ctx = requireContext().applicationContext
            // Save connects at once and says how it went, instead of leaving it to the next background sync.
            fun connect() {
                binding.serverSave.isEnabled = false
                background({
                    if (url != SyncStore.serverUrl(ctx).trimEnd('/')) Accountability.leaveServer(ctx, movingTo = url)
                    SyncStore.setServerUrl(ctx, url)
                    SyncStore.setEnrollCode(ctx, code)
                    Accountability.ensureEnrolled(ctx)
                }, always = { binding.serverSave.isEnabled = true; bind() }) {
                    editingServer = false
                    connected(url)
                    bind()
                    refreshPartners()
                }
            }
            // Moving an enrolled phone to another server cuts off its partners there: same guard as leaving.
            val moving = SyncStore.deviceId(ctx) != null && url != SyncStore.serverUrl(ctx).trimEnd('/')
            if (moving) UiUtil.guard(requireContext(), GuardPolicy.Action.LEAVE_SERVER) { connect() } else connect()
        }
        binding.serverLeave.setOnClickListener { leaveServer() }
        binding.moveButton.setOnClickListener { move() }
        binding.serverPage.setOnClickListener { openServerPage() }
        binding.inviteButton.setOnClickListener { invite() }
        binding.watchButton.setOnClickListener { join() }
        binding.groupStartButton.setOnClickListener { startGroup() }
        binding.groupJoinButton.setOnClickListener { join() }
    }

    override fun onResume() {
        super.onResume()
        bind()
        renderReplies()
        refreshPartners()
        askAboutMove()
        // Plan 13: once, after the update that replaced the partner system.
        if (app.focusfence.data.PartnerReset.noticeDue(requireContext())) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.partners_reset_title)
                .setMessage(R.string.partners_reset_body)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
        // An invite opened from a link (LinkActivity): the Join dialog, filled in, once.
        requireActivity().intent?.let { i ->
            i.getStringExtra(EXTRA_INVITE)?.let { invite -> i.removeExtra(EXTRA_INVITE); join(invite) }
            if (i.getBooleanExtra(EXTRA_JOIN, false)) { i.removeExtra(EXTRA_JOIN); join() }
        }
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun hasServer(): Boolean {
        if (SyncStore.serverUrl(requireContext()).isNotBlank()) return true
        Toast.makeText(requireContext(), R.string.acc_need_server, Toast.LENGTH_LONG).show()
        return false
    }

    /** Runs [work] off the main thread; failures become a toast, not a crash. */
    private fun <T> background(work: () -> T, always: () -> Unit = {}, done: (T) -> Unit) {
        io.execute {
            val r = runCatching(work)
            activity?.runOnUiThread {
                if (!isAdded || view == null) return@runOnUiThread
                always()
                r.onSuccess(done).onFailure {
                    Toast.makeText(requireContext(), getString(R.string.acc_failed, Accountability.friendly(it)), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private var editingServer = false

    /** Joined someone's report but isn't watched itself (its own background enrollment as a partner doesn't count). */
    private fun partnerOnly(): Boolean =
        !SyncStore.watchedItself(requireContext()) && SyncStore.seen(requireContext()).isNotEmpty()

    /** Nothing about partners is set up: the tab explains itself instead of opening on a server address. */
    private fun freshStart() = !editingServer && !partnerOnly() && SyncStore.deviceId(requireContext()) == null &&
        SyncStore.serverUrl(requireContext()).isBlank()

    private fun bindServer() {
        val fresh = freshStart()
        binding.groupsCard.visibility = if (fresh) View.GONE else View.VISIBLE
        binding.inviteCard.visibility = if (fresh) View.GONE else View.VISIBLE
        binding.serverTitle.setText(if (fresh) R.string.acc_fresh_title else R.string.acc_server_title)
        binding.serverHint.setText(if (fresh) R.string.acc_fresh_hint else R.string.acc_server_hint)
        (binding.syncStatus as View).visibility = if (fresh) View.GONE else View.VISIBLE
        // Rank: before there's a server nothing else works, so its card leads; once connected it's a status line at
        // the bottom and the partners come first.
        val list = binding.partnersList
        val card = binding.serverCard
        val connected = SyncStore.deviceId(requireContext()) != null || partnerOnly()
        val want = if (connected) list.childCount - 1 else 0
        if (list.indexOfChild(card) != want) {
            list.removeView(card)
            list.addView(card, if (connected) list.childCount else 0)
            if (connected) (list.getChildAt(0).layoutParams as ViewGroup.MarginLayoutParams).topMargin = 0
            list.requestLayout()
        }
        // Whichever cards are hidden, the server card keeps its own gap to its neighbour.
        (card.layoutParams as ViewGroup.MarginLayoutParams).apply {
            topMargin = if (connected) dp(12) else 0
            bottomMargin = if (connected) 0 else dp(12)
        }
        val open = !fresh && (editingServer || (SyncStore.deviceId(requireContext()) == null && !partnerOnly()))
        val v = if (open) View.VISIBLE else View.GONE
        (binding.serverInput.parent.parent as View).visibility = v
        (binding.enrollInput.parent.parent as View).visibility = v
        binding.serverSave.setText(when {
            fresh -> R.string.acc_fresh_button
            open -> R.string.acc_save
            partnerOnly() -> R.string.acc_watch_me_too
            else -> R.string.acc_change_server
        })
        binding.serverLeave.visibility = if (!open && SyncStore.deviceId(requireContext()) != null) View.VISIBLE else View.GONE
        // Plan 28: a phone on a server moves away from here; one that isn't on any can take over an old phone's place.
        val enrolled = SyncStore.deviceId(requireContext()) != null
        binding.moveButton.visibility = if (enrolled && !open || !enrolled && !partnerOnly()) View.VISIBLE else View.GONE
        binding.moveButton.setText(if (enrolled) R.string.mv_old_entry else R.string.mv_new_title)
        binding.serverHow.visibility = if (open || fresh) View.VISIBLE else View.GONE
        binding.serverHow.setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(getString(R.string.acc_server_how_url)))) }
        }
        binding.serverPage.visibility = if (!open && serverPageUrl().isNotEmpty()) View.VISIBLE else View.GONE
    }

    /** This phone's server, or for a phone that only reads reports, the server of the first one. */
    private fun serverPageUrl(): String = SyncStore.serverUrl(requireContext())
        .ifBlank { SyncStore.seen(requireContext()).firstOrNull()?.server.orEmpty() }

    /** The server's front page, in the browser. Nothing about this phone goes with it. */
    private fun openServerPage() {
        val url = serverPageUrl().trimEnd('/') + "/"
        try {
            startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(requireContext(), R.string.acc_no_browser, Toast.LENGTH_LONG).show()
        }
    }

    /** Plan 28. Moving away is as big as leaving the server, so it waits the same; taking over an old phone's place doesn't. */
    private fun move() {
        val ctx = requireContext()
        if (SyncStore.deviceId(ctx) == null) return startActivity(PhoneMoveActivity.intent(ctx, PhoneMoveActivity.NEW))
        UiUtil.guard(ctx, GuardPolicy.Action.LEAVE_SERVER) { startActivity(PhoneMoveActivity.intent(ctx, PhoneMoveActivity.OLD)) }
    }

    /** A partner approved another phone in this one's place, and it can still be stopped. Asked once per visit. */
    private fun askAboutMove() {
        val ctx = requireContext().applicationContext
        val m = app.focusfence.sync.PhoneMover.stoppable(ctx) ?: return
        if (askedMove == m.moveId) return
        askedMove = m.moveId
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.mv_stop_title, m.label))
            .setMessage(getString(R.string.mv_stop_body, m.by, DateUtils.formatDateTime(ctx, m.atMs, DateUtils.FORMAT_SHOW_TIME)))
            .setPositiveButton(R.string.mv_stop_yes) { _, _ ->
                background({ app.focusfence.sync.PhoneMover.stop(ctx, m) }) { Toast.makeText(ctx, R.string.mv_stop_done, Toast.LENGTH_LONG).show() }
            }
            .setNegativeButton(R.string.mv_stop_no, null)
            .show()
    }

    private var askedMove = ""

    private fun bind() {
        val ok = SyncStore.lastOk(requireContext())
        val configured = SyncStore.deviceId(requireContext()) != null
        binding.syncStatus.text = if (!configured && partnerOnly()) {
            val seen = SyncStore.seen(requireContext())
            resources.getQuantityString(R.plurals.acc_status_partner_only, seen.size, seen.size,
                seen.map { it.server.removePrefix("https://").trimEnd('/') }.distinct().joinToString())
        } else if (!configured) {
            app.focusfence.sync.PhoneMover.movedTo(requireContext())?.let { getString(R.string.mv_moved_title, it) + ". " + getString(R.string.mv_moved_body) }
                ?: getString(R.string.acc_status_none)
        } else {
            getString(
                R.string.acc_status,
                if (ok == 0L) getString(R.string.acc_status_never) else DateUtils.getRelativeTimeSpanString(ok).toString(),
                SyncStore.lastError(requireContext())?.let { getString(R.string.acc_status_error, it) } ?: "",
            ) + when (SyncStore.protocolStatus(requireContext())) {
                // D-041: say which side is behind, instead of leaving odd failures to guess at. Syncing keeps trying.
                app.focusfence.dns.Protocol.Status.SERVER_TOO_OLD -> "\n" + getString(R.string.acc_protocol_server_old)
                app.focusfence.dns.Protocol.Status.APP_TOO_OLD -> "\n" + getString(R.string.acc_protocol_app_old)
                else -> ""
            }
        }
        bindServer()
        renderPartners()
        renderWatches()
    }

    // ---- your partners ------------------------------------------------------

    /** "Your name: Sam ✎": what partners and group members call you. Shown once this phone is on a server. */
    private fun bindName() {
        val ctx = requireContext()
        val b = binding.nameButton
        b.visibility = if (SyncStore.deviceId(ctx) != null) View.VISIBLE else View.GONE
        val name = SyncStore.ownerName(ctx)
        b.text = if (name.isBlank()) getString(R.string.acc_name_set) else getString(R.string.acc_name_row, name)
        b.setOnClickListener {
            val input = EditText(ctx).apply { setText(name); setSelection(name.length); isSingleLine = true; setHint(R.string.acc_your_name) }
            val box = LinearLayout(ctx).apply {
                setPadding(dp(24), dp(8), dp(24), 0)
                addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.acc_your_name)
                .setView(box)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val n = input.text.toString().trim()
                    if (n.isNotEmpty() && n != name) {
                        val app = ctx.applicationContext
                        background({ Accountability.renameSelf(app, n) }) { bindName(); refreshPartners() }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun refreshPartners(then: ((Accountability.Partners) -> Unit)? = null) {
        bindName()
        if (SyncStore.serverUrl(requireContext()).isBlank() || SyncStore.deviceId(requireContext()) == null) return
        val ctx = requireContext().applicationContext
        background({ Accountability.partners(ctx) }) {
            partners = it
            renderPartners()
            then?.invoke(it)
        }
        background({ Accountability.groups(ctx) }) { groups = it; renderGroups() }
    }

    // ---- groups (plan 14) ---------------------------------------------------

    private var groups: List<Accountability.Group>? = null

    private fun renderGroups() {
        val c = binding.groupsList
        c.removeAllViews()
        // How-to text is for someone with nothing here yet.
        binding.groupsHint.visibility = if (groups.isNullOrEmpty()) View.VISIBLE else View.GONE
        for (g in groups.orEmpty()) {
            val names = g.members.joinToString(", ") { if (it.me) getString(R.string.grp_you) else it.name }
            c.addView(row(g.name, getString(R.string.grp_row, g.members.size, g.max, names), getString(R.string.grp_open)) { openGroup(g.id, g.name) })
        }
    }

    private fun openGroup(id: String, name: String) {
        startActivity(Intent(requireContext(), GroupActivity::class.java).putExtra(GroupActivity.EXTRA_GROUP, id).putExtra(GroupActivity.EXTRA_NAME, name))
    }

    /** Start a group (prototype screen 10): a name, then its code and QR code. Asks what partners call you first, once. */
    private fun startGroup() {
        if (!hasServer()) return
        fun named() = prompt(R.string.grp_name_hint) { name ->
            val ctx = requireContext().applicationContext
            background({ Accountability.createGroup(ctx, name) }) { code ->
                GroupUi.showCode(requireContext(), code, 5) { refreshPartners() }
                refreshPartners()
            }
        }
        if (SyncStore.ownerName(requireContext()).isNotBlank()) return named()
        prompt(R.string.acc_your_name) { me -> SyncStore.setOwnerName(requireContext(), me); named() }
    }

    /** A group's code typed or scanned (screen 11): say which group and who's in it, then join. */
    private fun confirmGroup(found: Accountability.Lookup, code: String, server: String, me: String) {
        if (found.full) {
            Toast.makeText(requireContext(), getString(R.string.grp_full, found.name), Toast.LENGTH_LONG).show(); return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.grp_confirm_title, found.name))
            .setMessage(getString(R.string.grp_confirm_text, found.members.joinToString(", ")))
            .setPositiveButton(R.string.grp_join_button) { _, _ ->
                val ctx = requireContext().applicationContext
                background({ Accountability.joinGroup(ctx, code, server, me) }) { g ->
                    Toast.makeText(requireContext(), getString(R.string.grp_you_joined, g.name), Toast.LENGTH_LONG).show()
                    bind(); refreshPartners()
                    openGroup(g.id, g.name)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Everyone who sees this phone's report, with their devices, and invites not used yet. */
    private fun renderPartners() {
        val c = binding.emailPartners
        c.removeAllViews()
        val all = partners ?: return
        binding.emailHint.visibility = if (all.partners.isEmpty() && all.invites.isEmpty()) View.VISIBLE else View.GONE
        if (all.partners.isEmpty() && all.invites.isEmpty()) {
            c.addView(note(getString(R.string.acc_none)))
            return
        }
        for (p in all.partners) {
            val sub = if (!p.ready) getString(R.string.acc_partner_waiting) else {
                getString(R.string.acc_sees_yours) + " · " + getString(when (p.alertsBy) { "app" -> R.string.acc_by_app; "email" -> R.string.acc_by_email; else -> R.string.acc_by_none }) +
                    (if (p.devices.size > 1) " · " + getString(R.string.acc_devices, p.devices.size) else "") + looked(p.lastViewMs)
            } + (if (p.groups.isNotEmpty()) " · " + p.groups.joinToString(", ") else "") + muted(p)
            c.addView(row(p.name, sub, getString(R.string.acc_details)) { partnerDetails(p) })
        }
        for (i in all.invites) {
            val left = ((i.expiresMs - System.currentTimeMillis()) / 3_600_000L).coerceAtLeast(1)
            val title = if (i.email.isNotEmpty()) getString(R.string.acc_invite_email_row, i.email) else getString(R.string.acc_invite_code_row)
            c.addView(row(title, getString(R.string.acc_invite_ends, left), getString(android.R.string.cancel)) {
                val ctx = requireContext().applicationContext
                background({ Accountability.cancelInvite(ctx, i.id) }) { refreshPartners() }
            })
        }
    }

    /** One partner: their devices (each one opens the report), how alerts reach them, and Remove. */
    private fun partnerDetails(p: Accountability.Partner) {
        // Plan 14: a group made this pair, so it's left through the group, not removed here.
        if (p.groups.isNotEmpty()) {
            MaterialAlertDialogBuilder(requireContext()).setTitle(p.name)
                .setMessage(getString(R.string.grp_partner_note, p.name, p.groups.joinToString(", ")))
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val lines = p.devices.joinToString("\n") { d ->
            "• ${d.label} (${getString(if (d.kind == "app") R.string.acc_device_app else R.string.acc_device_web)})" +
                if (d.ready) "" else " · " + getString(R.string.acc_device_waiting)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(p.name)
            .setMessage(getString(R.string.acc_partner_details, lines, p.email.ifEmpty { getString(R.string.acc_no_email) }))
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(R.string.acc_remove) { _, _ ->
                UiUtil.guard(requireContext(), GuardPolicy.Action.REMOVE_PARTNER) {
                    val ctx = requireContext().applicationContext
                    background({ Accountability.unlink(ctx, p) }) { refreshPartners() }
                }
            }
            .show()
    }

    /** Plan 12 §2: " · looked 2 hours ago" or " · hasn't opened the report yet". */
    private fun looked(ms: Long): String = when {
        ms <= 0L -> " · " + getString(R.string.acc_not_looked)
        else -> " · " + getString(R.string.acc_looked, DateUtils.getRelativeTimeSpanString(ms, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
    }

    /** Plan 13: what partners call this person, asked once, before the first invite. */
    private fun invite() {
        if (!hasServer()) return
        if (SyncStore.ownerName(requireContext()).isNotBlank()) return showInvite()
        prompt(R.string.acc_your_name) { name ->
            SyncStore.setOwnerName(requireContext(), name)
            showInvite()
        }
    }

    /**
     * Add a partner (the prototype's screen 2): a code and its QR code at once, for someone in the room or on the
     * phone, and an email box for someone who isn't. While it's open the list refreshes, and when a new partner's key
     * has gone over this says so and closes.
     */
    private fun showInvite() {
        val ctx = requireContext().applicationContext
        val readyBefore = partners?.partners?.count { it.ready } ?: 0
        background({ Accountability.createInvite(ctx) }) { inv ->
            val box = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(24), dp(8), dp(24), 0)
            }
            box.addView(TextView(requireContext()).apply {
                text = getString(R.string.acc_invite_howto)
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            })
            qr(inv.qrUrl)?.let { bmp ->
                box.addView(android.widget.ImageView(requireContext()).apply {
                    setImageBitmap(bmp)
                    contentDescription = getString(R.string.acc_qr_desc)
                    setPadding(0, dp(12), 0, dp(4))
                }, LinearLayout.LayoutParams(dp(200), dp(216)))
            }
            box.addView(TextView(requireContext()).apply {
                text = app.focusfence.dns.InviteLink.showCode(inv.code)
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium)
                letterSpacing = 0.12f
                gravity = Gravity.CENTER
                contentDescription = getString(R.string.acc_code_tap_copy)
                GroupUi.copyOnTap(this, inv.code)
            })
            box.addView(note(getString(R.string.acc_invite_meta, SyncStore.serverUrl(requireContext()).removePrefix("https://"))).apply { gravity = Gravity.CENTER })
            val email = EditText(requireContext()).apply {
                setHint(R.string.acc_invite_email_hint)
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                isSingleLine = true
            }
            box.addView(email, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.acc_invite)
                .setView(box)
                .setPositiveButton(R.string.acc_send_email, null)
                .setNeutralButton(R.string.acc_share, null)
                .setNegativeButton(R.string.acc_done, null)
                .create()
            // Someone joining now gets the key within about a minute: watch for it while this is open.
            val poll = object : Runnable {
                override fun run() {
                    if (!dialog.isShowing || !isAdded) return
                    app.focusfence.sync.Sync.kick(ctx)
                    refreshPartners { now ->
                        val joined = now.partners.filter { it.ready }
                        if (joined.size > readyBefore && dialog.isShowing) {
                            dialog.dismiss()
                            Toast.makeText(requireContext(), getString(R.string.acc_partner_joined, joined.last().name), Toast.LENGTH_LONG).show()
                        }
                    }
                    handler.postDelayed(this, 15_000)
                }
            }
            dialog.setOnShowListener {
                dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                    GroupUi.shareCode(requireContext(), getString(R.string.acc_invite_share, inv.qrUrl, app.focusfence.dns.InviteLink.showCode(inv.code)), inv.code, inv.qrUrl)
                }
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val address = email.text.toString().trim()
                    if (address.isEmpty()) { email.requestFocus(); return@setOnClickListener }
                    background({ Accountability.createInvite(ctx, address) }) { sent ->
                        Toast.makeText(requireContext(), getString(if (sent.emailed) R.string.acc_email_sent else R.string.acc_email_not_sent, address), Toast.LENGTH_LONG).show()
                        if (sent.emailed) email.setText("")
                        refreshPartners()
                    }
                }
                handler.postDelayed(poll, 15_000)
            }
            dialog.setOnDismissListener { handler.removeCallbacks(poll); refreshPartners() }
            dialog.show()
            refreshPartners()
        }
    }

    /** The invite's QR code: its /c/ link, so any camera app opens the join page, which offers this app. */
    private fun qr(text: String): android.graphics.Bitmap? = GroupUi.qr(text)

    /** Plan 21: a partner whose app can't show notifications, and how they hear of things instead. */
    private fun muted(p: Accountability.Partner): String {
        val apps = p.devices.filter { it.kind == "app" }
        if (apps.isEmpty() || apps.any { it.canNotify }) return ""
        return "\n" + getString(if (p.email.isNotEmpty()) R.string.acc_partner_muted_email else R.string.acc_partner_muted_none, p.name)
    }

    // ---- reports you see ----------------------------------------------------

    private fun renderWatches() {
        val c = binding.watchList
        c.removeAllViews()
        val seen = SyncStore.seen(requireContext())
        binding.watchHint.visibility = if (seen.isEmpty()) View.VISIBLE else View.GONE
        if (seen.isEmpty()) {
            c.addView(note(getString(R.string.acc_none)))
            return
        }
        val failing = app.focusfence.dns.SyncSteps.failedPartners(SyncStore.steps(requireContext()))
        if (!app.focusfence.sync.SyncWorker.canNotify(requireContext())) {
            c.addView(row(getString(R.string.acc_notify_off_title), getString(R.string.acc_notify_off_body), getString(R.string.acc_notify_off_open)) {
                startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, requireContext().packageName))
            })
        }
        for (s in seen) {
            val down = failing[s.id]
            val sub = when {
                !s.linkGone && down != null -> getString(R.string.acc_watch_unreachable,
                    s.server.removePrefix("https://").trimEnd('/'), DateUtils.getRelativeTimeSpanString(down.atMs))
                s.linkGone -> getString(R.string.acc_watch_gone)
                s.reportKey.isEmpty() -> getString(R.string.seen_waiting_title, s.owner)
                s.lastFetchMs > 0 -> getString(R.string.acc_you_see_checked, DateUtils.getRelativeTimeSpanString(s.lastFetchMs))
                else -> getString(R.string.seen_ready_row)
            } + (if (s.group.isNotEmpty()) " · " + s.group else "")
            c.addView(row(s.owner, sub, getString(R.string.acc_open_report)) {
                startActivity(Intent(requireContext(), PartnerReportActivity::class.java).putExtra(PartnerReportActivity.EXTRA_SEEN, s.id))
            })
        }
        if (seen.any { it.reportKey.isNotEmpty() && !it.linkGone }) {
            c.addView(MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(R.string.mv_approve_entry)
                setOnClickListener { startActivity(PhoneMoveActivity.intent(requireContext(), PhoneMoveActivity.APPROVE)) }
            })
        }
    }

    /**
     * Join with a code (the prototype's screen 4): the 8 characters from their phone and your name. A bare code needs
     * the server, filled in with this phone's own when it has one; a link opened from the invite page carries its own.
     */
    private fun join(prefill: String? = null) {
        val own = SyncStore.serverUrl(requireContext())
        val box = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        fun input(hint: Int, type: Int, value: String = ""): Pair<com.google.android.material.textfield.TextInputLayout, com.google.android.material.textfield.TextInputEditText> {
            val layout = com.google.android.material.textfield.TextInputLayout(requireContext(), null, com.google.android.material.R.attr.textInputOutlinedStyle)
            val edit = com.google.android.material.textfield.TextInputEditText(layout.context).apply { inputType = type; isSingleLine = true; setText(value) }
            layout.hint = getString(hint)
            layout.addView(edit)
            box.addView(layout, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
            return layout to edit
        }
        // One box for whatever they were given: a code (the dash is added as you type), a /c/ or /j/ link, a whole
        // shared message, or the admin page's Server message. The server box shows only when a bare code needs one.
        val (codeBox, code) = input(R.string.acc_join_code, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, prefill.orEmpty())
        codeBox.helperText = getString(R.string.acc_join_code_help)
        val (serverBox, server) = input(R.string.acc_join_server, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI, own.removePrefix("https://"))
        val (_, name) = input(R.string.acc_join_name, android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS,
            SyncStore.ownerName(requireContext()))
        name.filters = arrayOf(android.text.InputFilter.LengthFilter(60))
        fun refresh() {
            val t = code.text?.toString().orEmpty()
            val parsed = app.focusfence.dns.InviteLink.parse(t)
            val bare = parsed == null && app.focusfence.dns.InviteLink.normalizeCode(t).length == 8
            serverBox.visibility = if (bare && own.isBlank()) View.VISIBLE else View.GONE
            codeBox.helperText = when (parsed) {
                is app.focusfence.dns.InviteLink.Parsed.Join -> getString(R.string.acc_join_from_link, parsed.server.removePrefix("https://"))
                is app.focusfence.dns.InviteLink.Parsed.Server -> getString(R.string.acc_join_is_server, parsed.server.removePrefix("https://"))
                else -> getString(R.string.acc_join_code_help)
            }
        }
        var formatting = false
        code.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                if (formatting || e == null) return
                val t = e.toString()
                // Only something that looks like a code being typed is reformatted (XXXX-XXXX); links and messages stay.
                if (t.length <= 10 && t.all { it.isLetterOrDigit() || it == '-' || it == ' ' }) {
                    val n = t.uppercase().filter { it.isLetterOrDigit() }.take(8)
                    val f = if (n.length > 4) n.substring(0, 4) + "-" + n.substring(4) else n
                    if (f != t) { formatting = true; e.replace(0, e.length, f); formatting = false }
                }
                refresh()
            }
        })
        refresh()
        val buttons = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        buttons.addView(MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(R.string.acc_paste)
            setOnClickListener {
                val clip = requireContext().getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
                clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(requireContext())?.toString()?.trim()?.let { code.setText(it); code.setSelection(code.text?.length ?: 0) }
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        // The camera app reads the QR code and opens its /c/ page, whose button comes back here with the code filled
        // in. No scanner of our own: no camera permission, nothing to maintain.
        buttons.addView(MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(R.string.acc_scan_qr)
            setOnClickListener {
                runCatching { startActivity(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
                    .onFailure { Toast.makeText(requireContext(), R.string.acc_no_camera, Toast.LENGTH_LONG).show() }
            }
        })
        box.addView(buttons)
        box.addView(note(getString(R.string.acc_join_scan)))
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.acc_watch_add)
            .setView(box)
            .setPositiveButton(R.string.acc_join) { _, _ ->
                val ctx = requireContext().applicationContext
                val text = code.text?.toString().orEmpty().trim()
                val srv = if (serverBox.visibility == View.VISIBLE) server.text?.toString().orEmpty() else own
                val me = name.text.toString()
                // One code box for both kinds (plan 14): a group's code gets its own confirmation, with who's in it.
                val parsed = app.focusfence.dns.InviteLink.parse(text)
                val linked = parsed as? app.focusfence.dns.InviteLink.Parsed.Join
                val bare = linked?.code?.takeIf { it.isNotEmpty() }
                    ?: app.focusfence.dns.InviteLink.normalizeCode(text).takeIf { it.length == 8 && parsed == null }
                val groupServer = linked?.server ?: srv
                if (bare != null) {
                    background({ runCatching { Accountability.lookup(ctx, bare, groupServer) }.getOrNull() }) { found ->
                        if (found?.kind == "group") confirmGroup(found, bare, groupServer, me) else joinPartner(ctx, text, me, srv)
                    }
                    return@setPositiveButton
                }
                joinPartner(ctx, text, me, srv)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun joinPartner(ctx: android.content.Context, text: String, me: String, srv: String) {
                background({ Accountability.join(ctx, text, me, srv) }) { owner ->
                    if (owner.isEmpty()) {
                        // It was the server's message: this phone is now on that server.
                        binding.serverInput.setText(SyncStore.serverUrl(requireContext()))
                        binding.enrollInput.setText(SyncStore.enrollCode(requireContext()))
                        connected(SyncStore.serverUrl(requireContext()))
                        bind(); refreshPartners()
                        return@background
                    }
                    Toast.makeText(requireContext(), getString(R.string.acc_joined, owner), Toast.LENGTH_LONG).show()
                    bind()
                    SyncStore.seen(requireContext()).lastOrNull()?.let {
                        startActivity(Intent(requireContext(), PartnerReportActivity::class.java).putExtra(PartnerReportActivity.EXTRA_SEEN, it.id))
                    }
                }
    }

    /** Connected: say so, and the first time on this server, what its operator can see (journey 3). */
    private fun connected(server: String) {
        val ctx = requireContext()
        if (Accountability.operatorNoteDue(ctx, server)) {
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.acc_connected)
                .setMessage(getString(R.string.acc_operator_note, server.removePrefix("https://")))
                .setPositiveButton(android.R.string.ok, null)
                .show()
        } else Toast.makeText(ctx, R.string.acc_connected, Toast.LENGTH_LONG).show()
    }

    private fun leaveServer() {
        val ctx = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.acc_leave_server)
            .setMessage(R.string.acc_leave_confirm)
            .setPositiveButton(R.string.acc_leave_server) { _, _ ->
                UiUtil.guard(requireContext(), GuardPolicy.Action.LEAVE_SERVER) {
                    background({ Accountability.leaveServer(ctx) }) {
                        Toast.makeText(requireContext(), R.string.acc_left_server, Toast.LENGTH_LONG).show()
                        binding.serverInput.setText("")
                        binding.enrollInput.setText("")
                        bind()
                        refreshPartners()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---- small view helpers -------------------------------------------------

    private fun prompt(hintRes: Int, onOk: (String) -> Unit) {
        val input = EditText(requireContext()).apply { setHint(hintRes); isSingleLine = true }
        val box = LinearLayout(requireContext()).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(hintRes)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ -> onOk(input.text.toString().ifBlank { "Partner" }) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private var allReplies = false

    /** Plan 22 step 3: what partners said back, newest first; the note only this phone can read. */
    private fun renderReplies() {
        val ctx = requireContext()
        val list = app.focusfence.data.ReplyStore.all(ctx)
        binding.repliesCard.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        val c = binding.repliesList
        c.removeAllViews()
        val goals = app.focusfence.data.GoalStore.all(ctx).associateBy { it.id }
        for (r in if (allReplies) list else list.take(3)) {
            val about = when {
                r.about.startsWith("goal:") -> goals[r.about.removePrefix("goal:")]?.let { getString(R.string.reply_about_goal, it.title) }
                    ?: getString(R.string.reply_about_goal_gone)
                r.about.startsWith("alert:") -> getString(R.string.reply_about_alert,
                    DateUtils.formatDateTime(ctx, r.about.removePrefix("alert:").toLongOrNull() ?: r.t, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY))
                else -> getString(R.string.reply_about_report)
            }
            c.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                addView(TextView(ctx).apply {
                    text = r.text
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                })
                val note = r.note ?: if (r.noteLost) getString(R.string.reply_note_lost) else null
                if (note != null) addView(TextView(ctx).apply {
                    text = if (r.note != null) "“$note”" else note
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                    setPadding(0, dp(2), 0, 0)
                })
                addView(TextView(ctx).apply {
                    text = "$about · ${DateUtils.getRelativeTimeSpanString(r.t)}"
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                    setPadding(0, dp(2), 0, 0)
                })
            })
        }
        if (!allReplies && list.size > 3) {
            c.addView(MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                text = getString(R.string.reply_more, list.size)
                setOnClickListener { allReplies = true; renderReplies() }
            })
        }
    }

    private fun note(text: String) = TextView(requireContext()).apply {
        this.text = text
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun row(title: String, subtitle: String, action: String, onAction: () -> Unit): View =
        LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = title
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                })
                addView(TextView(context).apply {
                    text = subtitle
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                text = action
                setOnClickListener { onAction() }
            })
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val ARG_TAB = "tab"
        /** An invite link from [LinkActivity] (focusfence://join…); opens Join, filled in. */
        const val EXTRA_INVITE = "invite"
        /** Open the Join dialog, empty (the partner screen's "Join someone"). */
        const val EXTRA_JOIN = "join"
        fun asTab() = AccountabilityFragment().apply { arguments = Bundle().apply { putBoolean(ARG_TAB, true) } }
    }
}
