package app.focusfence.ui

import android.content.Context
import app.focusfence.UiUtil
import app.focusfence.data.CaptureStats
import app.focusfence.data.MonitorSettings
import app.focusfence.dns.HomeStatus
import app.focusfence.dns.WatchScope
import app.focusfence.monitor.Monitor
import app.focusfence.monitor.ScreenCapture
import app.focusfence.vpn.DnsVpnService

/** Reads the live state [HomeStatus] decides from. Home and the widget ask here, so they can't disagree. */
object Health {
    fun checks(context: Context): HomeStatus.Checks {
        val shots = MonitorSettings.screenshotsEnabled(context)
        val snap = CaptureStats.snapshot(context)
        return HomeStatus.checks(
            shots, MonitorSettings.textEnabled(context), ScreenCapture.available, UiUtil.isUrlFilterEnabled(context),
            Monitor.a11yConnected,
            MonitorSettings.watchMode(context) == WatchScope.Mode.ALL || MonitorSettings.watchedApps(context).isNotEmpty(),
            // As on the Checks screen: failures at least as many as pictures taken.
            snap.failed > 0 && snap.failed >= snap.taken,
            MonitorSettings.aiEnabled(context) && CaptureStats.verifierFailed(context) == true,
        )
    }

    fun filterProblem(): Boolean = DnsVpnService.isRunning && DnsVpnService.health !in setOf("ok", "offline")

    fun overall(context: Context): HomeStatus.Overall = HomeStatus.overall(DnsVpnService.isRunning, filterProblem(), checks(context), app.focusfence.data.PauseStore.running(context))
}
