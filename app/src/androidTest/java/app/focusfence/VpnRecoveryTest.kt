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

/**
 * Plan 21 (R2, R13, R17): the filter's lifecycle on a real Android. VPN consent is granted with appops, as a person
 * would by tapping OK once. Runs in CI's emulator job.
 */
@RunWith(AndroidJUnit4::class)
class VpnRecoveryTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    private fun shell(cmd: String) = inst.uiAutomation.executeShellCommand(cmd).close()

    private fun waitFor(ms: Long, what: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (what()) return true; Thread.sleep(200) }
        return what()
    }

    private fun send(action: String) = ContextCompat.startForegroundService(ctx, Intent(ctx, DnsVpnService::class.java).setAction(action))

    @Before fun grant() {
        shell("appops set ${ctx.packageName} ACTIVATE_VPN allow")
        shell("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS")
        Thread.sleep(500)
        send(DnsVpnService.ACTION_START)
        assertTrue("filter didn't start", waitFor(20_000) { DnsVpnService.isRunning })
    }

    @After fun stop() {
        if (DnsVpnService.isRunning) send(DnsVpnService.ACTION_STOP)
        waitFor(10_000) { !DnsVpnService.isRunning }
    }

    @Test fun aDeadTunnelIsNoticedAndRestarted() {
        DnsVpnService.closeTunnelForTest()
        assertTrue("dead tunnel left running", waitFor(10_000) { !DnsVpnService.isRunning })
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
