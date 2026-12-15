package app.focusfence

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import app.focusfence.dns.InviteLink

/**
 * Opens partner invites in the app instead of the browser, so whoever taps one joins with this phone (alerts as
 * notifications) rather than in a browser by mistake. The way in is the "Open in the app" button on every server's
 * invite page (`focusfence://join?server=…&code=…`). Android App Links were left out on purpose (maintainer's call, 2026-11-25):
 * they verify only hosts built into the app, which would make one server special.
 * Nothing is joined here: the Join page opens filled in, and the person still taps Join.
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val invite = intent?.data?.toString()?.takeIf { InviteLink.fromOpened(it) != null }
        // Plan 28: the old phone's QR code, opened on the new one.
        val move = intent?.data?.toString()?.takeIf { app.focusfence.dns.PhoneMove.parseLink(it) != null }
        if (move != null) {
            startActivity(PhoneMoveActivity.intent(this, PhoneMoveActivity.NEW, move).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            return finish()
        }
        // Logged without the link itself: an emailed invite's secret is in it.
        app.focusfence.data.EventLog.init(this)
        app.focusfence.data.EventLog.diag(app.focusfence.dns.LogEvents.service(System.currentTimeMillis(), "link",
            if (invite == null) "not_invite" else "invite_opened"))
        if (invite == null) {
            Toast.makeText(this, R.string.link_not_invite, Toast.LENGTH_LONG).show()
        } else {
            // Plan 29: a phone that isn't protected itself gets the one-page join; the full Partners screen is for the rest.
            val partner = !app.focusfence.sync.SyncStore.watchedItself(this) && !app.focusfence.vpn.DnsVpnService.isRunning
            startActivity(Intent(this, if (partner) PartnerJoinActivity::class.java else AccountabilityActivity::class.java)
                .putExtra(AccountabilityFragment.EXTRA_INVITE, invite)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
        finish()
    }
}
