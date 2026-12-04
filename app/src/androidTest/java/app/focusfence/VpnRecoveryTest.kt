package app.focusfence

import android.content.Intent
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

    /** Runs [cmd] as the shell user and waits for it: the output has to be read to the end or it may not finish. */
    private fun shell(cmd: String): String =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(cmd)).use { it.readBytes().decodeToString() }

    private fun waitFor(ms: Long, what: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (what()) return true; Thread.sleep(200) }
        return what()
    }

    private fun send(action: String) = ContextCompat.startForegroundService(ctx, Intent(ctx, DnsVpnService::class.java).setAction(action))

    @Before fun grant() {
        shell("appops set ${ctx.packageName} ACTIVATE_VPN allow")
        shell("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS")
        assertTrue("VPN consent not granted: " + shell("appops get ${ctx.packageName} ACTIVATE_VPN"),
            waitFor(5_000) { android.net.VpnService.prepare(ctx) == null })
        send(DnsVpnService.ACTION_START)
        assertTrue("filter didn't start: " + shell("dumpsys activity services ${ctx.packageName}").take(400),
            waitFor(20_000) { DnsVpnService.isRunning })
    }

    @After fun stop() {
        if (DnsVpnService.isRunning) send(DnsVpnService.ACTION_STOP)
        waitFor(10_000) { !DnsVpnService.isRunning }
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

    @Test fun turnedOffStaysOff() {
        send(DnsVpnService.ACTION_STOP)
        assertTrue(waitFor(10_000) { !DnsVpnService.isRunning })
        assertFalse(VpnWanted.get(ctx))
        app.focusfence.vpn.VpnKeeper.check(ctx)
        Thread.sleep(5_000)
        assertFalse("restarted after a deliberate stop", DnsVpnService.isRunning)
    }
}
