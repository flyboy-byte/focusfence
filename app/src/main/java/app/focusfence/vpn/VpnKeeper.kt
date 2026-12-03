package app.focusfence.vpn

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.focusfence.R
import app.focusfence.data.EventLog
import app.focusfence.dns.LogEvents
import app.focusfence.dns.VpnRevive
import app.focusfence.monitor.Monitor

/**
 * Starts the filter again when the owner left it on and it isn't running, and says so when it stays off (plan 19,
 * rules in [VpnRevive]). Called as the last step of `Monitor`'s integrity check, so "stopped" is in the trail, and on
 * its way to partners, before anything is repaired: a gap fixed in seconds is still not a silent one.
 */
object VpnKeeper {

    fun check(context: Context) {
        val wanted = VpnWanted.get(context)
        val running = DnsVpnService.isRunning
        val restarting = SystemClock.elapsedRealtime() < DnsVpnService.restartingUntil
        val blocked = wanted && !running && !restarting && blocked(context)
        val before = VpnWanted.reviveState(context)
        val now = System.currentTimeMillis()
        val plan = VpnRevive.plan(wanted, running, restarting, blocked, before, now)
        if (plan.state != before) VpnWanted.setReviveState(context, plan.state)
        if (plan.tell) tellStillOff(context, now, (now - plan.state.offSince) / 60_000)
        if (plan.start) start(context, now)
    }

    /**
     * Every automatic start asks here first ([VpnRevive.autoStart]), so none of them takes the VPN slot from another
     * app. `prepare` is asked by the caller only after this says yes.
     */
    fun mayAutoStart(context: Context, why: VpnRevive.AutoWhy): Boolean = VpnRevive.autoStart(
        why, VpnWanted.get(context), DnsVpnService.isRunning, VpnWanted.revoked(context),
        !DnsVpnService.isRunning && otherVpnActive(context),
    )

    /**
     * The order matters. `VpnService.prepare` is not only a question: for an app the owner approved before, Android
     * takes the VPN slot back from another app (unless that one is Always-on). So it is only asked once nothing else
     * rules a start out.
     */
    private fun blocked(context: Context): Boolean =
        VpnWanted.revoked(context) || otherVpnActive(context) || VpnService.prepare(context) != null

    /** Only meaningful while our filter isn't running: any VPN network then belongs to someone else. */
    fun otherVpnActive(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    private fun start(context: Context, now: Long) {
        EventLog.activity(LogEvents.service(now, "vpn", "revive"), urgent = true)
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_START),
            )
            Monitor.perf.count("vpn_revive")
        } catch (e: IllegalStateException) {
            // Android 12+ refuses a start from the background (ForegroundServiceStartNotAllowedException) unless the
            // app is exempt from battery optimization. Tapping the notification is allowed to start it.
            failed(context, now, e)
        } catch (e: SecurityException) {
            failed(context, now, e)
        }
    }

    private fun failed(context: Context, now: Long, e: Exception) {
        Monitor.perf.count("vpn_revive_fail")
        EventLog.diag(LogEvents.error(now, "vpn", "revive", e.javaClass.simpleName))
        DnsVpnService.postStoppedAlert(context, R.string.alert_stopped_still_off)
    }

    private fun tellStillOff(context: Context, now: Long, minutes: Long) {
        Monitor.perf.count("vpn_still_off")
        EventLog.activity(LogEvents.service(now, "vpn", "still_off", "min=$minutes"), urgent = true)
        DnsVpnService.postStoppedAlert(context, R.string.alert_stopped_still_off)
        app.focusfence.sync.Sync.kick(context)
    }
}
