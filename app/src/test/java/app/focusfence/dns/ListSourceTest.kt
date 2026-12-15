package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ListSourceTest {
    @Test fun noDownloadMeansBuiltInOrNothing() {
        assertFalse(ListSource.useDownloaded(null, 100, hasBuiltIn = true))
        assertFalse(ListSource.useDownloaded(null, 100, hasBuiltIn = false))
    }

    @Test fun listWithNoBuiltInCopyUsesAnyDownload() {
        assertTrue(ListSource.useDownloaded(5, 100, hasBuiltIn = false))
    }

    @Test fun anAppUpdateHidesAnOlderDownload() {
        assertFalse(ListSource.useDownloaded(99, 100, hasBuiltIn = true))
        assertTrue(ListSource.useDownloaded(100, 100, hasBuiltIn = true))
        assertTrue(ListSource.useDownloaded(500, 100, hasBuiltIn = true))
    }

    @Test fun theCoreListsShipInTheApp() {
        val core = Categories.BUNDLES.filter { it.core }
        assertEquals(setOf("adult", "bypass"), core.map { it.id }.toSet())
        for (b in core) {
            val file = File("src/main/assets/${b.builtIn}")
            assertTrue("${b.id} snapshot missing", file.exists())
            val hosts = file.useLines { HostsParser.parse(it) }
            assertTrue("${b.id} has ${hosts.size} entries", hosts.size > 10_000)
        }
        assertTrue(Blocklist.matches("sub.${firstEntry("adult")}", File("src/main/assets/lists/adult.txt").useLines { HostsParser.parse(it) }))
    }

    @Test fun onlyTheCoreListsAreBuiltIn() {
        assertEquals(setOf("adult", "bypass"), Categories.BUNDLES.filter { it.builtIn != null }.map { it.id }.toSet())
    }

    private fun firstEntry(id: String): String =
        File("src/main/assets/lists/$id.txt").useLines { l -> l.first { it.isNotBlank() && !it.startsWith("#") } }
}
