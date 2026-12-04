package app.focusfence.server

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RestoreAccessCheckTest {
    private val now = 1_800_000_000_000L
    private val current = Files.createTempDirectory("ff-authority").toFile()
    private val staged = Files.createTempDirectory("ff-staged").toFile()

    @Test
    fun restoredPartnerBrowserGroupAndCodeAreRejected() {
        val store = Store(current)
        val owner = store.createDevice("synthetic-owner", now)
        val peer = store.createDevice("synthetic-peer", now)
        val browser = Store.PartnerDevice("browser", Store.KIND_WEB, "Synthetic", "synthetic-reader", now, sealed = "sealed")
        store.updateDevice(owner.id) {
            it.partners = listOf(
                Store.Partner("removed", "Synthetic", "synthetic-private-token", now),
                Store.Partner("kept", "Synthetic", "synthetic-other-token", now, devices = listOf(browser),
                    memberDeviceId = peer.id, groupIds = listOf("group")),
            )
        }
        store.saveGroup(Store.Group("group", "Synthetic", members = listOf(Store.GroupMember(peer.id, "Synthetic", now))))
        val codes = EnrollCodes(File(current, "codes.json"))
        val (_, code) = codes.create("Synthetic", now)
        assertTrue(current.copyRecursively(staged, overwrite = true))
        assertEquals(emptyList(), RestoreAccessCheck.compare(staged, current, now))

        store.updateDevice(owner.id) { device ->
            device.partners = device.partners.filter { it.id != "removed" }.onEach {
                it.devices = emptyList()
                it.groupIds = emptyList()
            }
        }
        store.saveGroup(Store.Group("group", "Synthetic"))
        assertTrue(codes.revoke(code.id))

        val output = mutableListOf<String>()
        assertEquals(1, RestoreAccessCheck.command(listOf(staged.path, current.path), now, output::add))
        listOf("Partner link", "Partner device", "Group membership", "Group report access", "Enrollment code").forEach { category ->
            assertTrue(output.any { it.startsWith(category) }, output.toString())
        }
        assertTrue(output.none { "synthetic-" in it }, output.toString())
        assertEquals(2, Store(staged).device(owner.id)!!.partners.size)
    }

    @Test
    fun missingAndSameAuthorityFailClosed() {
        val store = Store(staged)
        val device = store.createDevice("synthetic-owner", now)
        assertTrue(RestoreAccessCheck.compare(staged, current, now).isNotEmpty())
        assertTrue(RestoreAccessCheck.compare(staged, staged, now).isNotEmpty())
        assertTrue(staged.copyRecursively(current, overwrite = true))
        File(current, "devices/${device.id}.json").writeText("{")
        assertTrue(RestoreAccessCheck.compare(staged, current, now).isNotEmpty())
    }
}
