package app.focusfence.ui

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.widget.Button
import app.focusfence.R
import app.focusfence.data.ExcludedAppsStore
import app.focusfence.dns.FilterCheck
import app.focusfence.dns.FilterCheck.Result
import app.focusfence.vpn.DnsVpnService
import app.focusfence.vpn.VpnKeeper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.net.InetAddress
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Runs [FilterCheck] from a button and says what it found, with the one setting to open when something is in the way. */
object FilterCheckUi {
    private const val WAIT_S = 8L

    fun attach(activity: Activity, button: Button) = button.setOnClickListener { run(activity, button) }

    private fun run(activity: Activity, button: Button) {
        val label = button.text
        button.isEnabled = false
        button.setText(R.string.check_running)
        val ctx = activity.applicationContext
        Thread {
            val running = DnsVpnService.isRunning
            if (running) DnsVpnService.refreshAlwaysOn()
            val result = FilterCheck.result(
                running, !running && VpnKeeper.otherVpnActive(ctx), DnsVpnService.alwaysOnState == "lockdown",
                Settings.Global.getString(ctx.contentResolver, "private_dns_mode") == "hostname", running && stopped(),
            )
            activity.runOnUiThread {
                button.isEnabled = true
                button.text = label
                if (!activity.isFinishing && !activity.isDestroyed) show(activity, result)
            }
        }.start()
    }

    /** An unanswered lookup can hang for half a minute, so it runs on its own thread and is given up on. */
    internal fun stopped(): Boolean {
        app.focusfence.data.ConnectionLog.mark(app.focusfence.dns.Connections.Kind.CHECK)
        val lookup = FutureTask { InetAddress.getAllByName(FilterCheck.name(System.nanoTime())).all { it.isAnyLocalAddress } }
        Thread(lookup).apply { isDaemon = true }.start()
        return runCatching { lookup.get(WAIT_S, TimeUnit.SECONDS) }.getOrDefault(false)
    }

    private fun show(activity: Activity, r: Result) {
        val (title, body) = when (r) {
            Result.WORKS -> R.string.check_works to R.string.check_works_body
            Result.OFF -> R.string.check_off to R.string.check_off_body
            Result.OTHER_VPN -> R.string.check_off to R.string.check_other_vpn_body
            Result.LOCKDOWN -> R.string.check_lockdown to R.string.onb_lockdown
            Result.PRIVATE_DNS -> R.string.check_not_reached to R.string.check_private_dns_body
            Result.NOT_REACHED -> R.string.check_not_reached to R.string.check_not_reached_body
        }
        val left = if (r == Result.WORKS) ExcludedAppsStore.get(activity).size else 0
        val extra = if (left > 0) "\n\n" + activity.resources.getQuantityString(R.plurals.check_excluded, left, left) else ""
        MaterialAlertDialogBuilder(activity).setTitle(title).setMessage(activity.getString(body) + extra)
            .setPositiveButton(android.R.string.ok, null)
            .apply {
                when (r) {
                    Result.LOCKDOWN, Result.OTHER_VPN -> setNeutralButton(R.string.onb_lockdown_action) { _, _ -> open(activity, Settings.ACTION_VPN_SETTINGS) }
                    Result.PRIVATE_DNS -> setNeutralButton(R.string.onb_private_dns_action) { _, _ -> open(activity, Settings.ACTION_WIRELESS_SETTINGS) }
                    else -> Unit
                }
            }.show()
    }

    private fun open(activity: Activity, action: String) { runCatching { activity.startActivity(Intent(action)) } }
}
