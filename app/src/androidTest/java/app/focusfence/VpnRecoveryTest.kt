package app.focusfence

import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.focusfence.vpn.DnsVpnService
import app.focusfence.vpn.VpnWanted
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Plan 21 (R2, R13, R17): the filter's lifecycle on a real Android. VPN consent is granted with appops, as a person
 * would by tapping OK once. Runs in CI's emulator job.
 */
@RunWith(AndroidJUnit4::class)
class VpnRecoveryTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val service = ComponentName(ctx, DnsVpnService::class.java)

    /** Runs [cmd] as the shell user and waits for it: the output has to be read to the end or it may not finish. */
    private fun shell(cmd: String): String =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(cmd)).use { it.readBytes().decodeToString() }

    private fun waitFor(ms: Long, what: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) { if (what()) return true; Thread.sleep(200) }
        return what()
    }

    private fun send(action: String) = ContextCompat.startForegroundService(ctx, Intent(ctx, DnsVpnService::class.java).setAction(action))

    private fun serviceState() = shell("dumpsys activity services ${ctx.packageName}")

    private fun awaitServiceTeardown() {
        // The service clears isRunning before releasing the tunnel and calling stopSelf().
        // A subsequent test must wait for Android to remove the service record as well.
        val stopped = waitFor(45_000) { // 15 s timed out twice on CI's slow emulator (2026-12-21)
            !DnsVpnService.isRunning && serviceState().let { state ->
                service.flattenToShortString() !in state && service.flattenToString() !in state
            }
        }
        assertTrue(if (stopped) "" else "Filter service did not finish teardown: " + serviceState().take(1_000), stopped)
    }

    @Before fun grant() {
        shell("appops set ${ctx.packageName} ACTIVATE_VPN allow")
        shell("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS")
        val prepared = waitFor(5_000) { android.net.VpnService.prepare(ctx) == null }
        assertTrue(if (prepared) "" else "VPN consent not granted: " + shell("appops get ${ctx.packageName} ACTIVATE_VPN"), prepared)
        send(DnsVpnService.ACTION_START)
        val started = waitFor(20_000) { DnsVpnService.isRunning }
        assertTrue(if (started) "" else "Filter did not start: " + serviceState().take(1_000), started)
    }

    @After fun stop() {
        if (DnsVpnService.isRunning) send(DnsVpnService.ACTION_STOP)
        awaitServiceTeardown()
    }

    @Test fun aDeadTunnelIsNoticedAndRestarted() {
        var armed = false
        inst.runOnMainSync { armed = DnsVpnService.failReaderOnNextPacketForTest() }
        assertTrue("filter reader was not ready for fault injection", armed)
        // Reach the test tunnel directly. A system lookup can be cached or use a different network during setup.
        val target = InetAddress.getByName(DnsVpnService.VPN4_DNS)
        val data = byteArrayOf(0)
        val packet = DatagramPacket(data, data.size, target, 53)
        DatagramSocket().use { socket ->
            assertTrue("dead tunnel left running", waitFor(15_000) {
                if (!DnsVpnService.isRunning) true
                else {
                    runCatching { socket.send(packet) }
                    false
                }
            })
        }
        assertTrue("owner's choice lost", VpnWanted.get(ctx))
        assertTrue("not restarted", waitFor(40_000) { DnsVpnService.isRunning })
    }

    /** Plan 29 B: "Check it works" on a real tunnel. It must pass with the filter on and not once it's off. */
    @Test fun checkItWorksTellsTheTruth() {
        assertTrue("test lookup not stopped by a running filter", waitFor(20_000) { app.focusfence.ui.FilterCheckUi.stopped() })
        send(DnsVpnService.ACTION_STOP)
        awaitServiceTeardown()
        assertFalse("passed with the filter off", app.focusfence.ui.FilterCheckUi.stopped())
    }

    /**
     * Plan 30: does restarting the tunnel clear Android's memory of a blocked answer? A name a rule blocks is looked up
     * (the filter answers 0.0.0.0, cacheable), then a pause starts and the tunnel restarts the way the app does it. The
     * same name must then be passed on to the real resolver, which has no such host. Unproven until CI says so.
     */
    @Test fun aPauseOpensWhatWasJustBlocked() {
        val name = "pause-cache-test.invalid"
        app.focusfence.data.BlocklistStore.upsert(ctx, app.focusfence.dns.BlockRule(name))
        try {
            assertTrue("rule not applied", waitFor(15_000) {
                runCatching { java.net.InetAddress.getAllByName(name).all { it.isAnyLocalAddress } }.getOrDefault(false)
            })
            app.focusfence.data.PauseStore.start(ctx)
            inst.runOnMainSync { app.focusfence.UiUtil.restartVpnIfRunning(ctx) }
            val opened = waitFor(30_000) {
                runCatching { java.net.InetAddress.getAllByName(name); false }.getOrElse { it is java.net.UnknownHostException }
            }
            assertTrue("a blocked answer survived the pause and the tunnel restart", opened)
        } finally {
            app.focusfence.data.PauseStore.end(ctx, early = true)
            app.focusfence.data.BlocklistStore.remove(ctx, name)
            // The restart above may still be coming back up; let it settle so teardown starts from a running filter.
            waitFor(20_000) { DnsVpnService.isRunning }
        }
    }

    @Test fun turnedOffStaysOff() {
        send(DnsVpnService.ACTION_STOP)
        awaitServiceTeardown()
        assertFalse(VpnWanted.get(ctx))
        app.focusfence.vpn.VpnKeeper.check(ctx)
        Thread.sleep(5_000)
        assertFalse("restarted after a deliberate stop", DnsVpnService.isRunning)
    }
}
