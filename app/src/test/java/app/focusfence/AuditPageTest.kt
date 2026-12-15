package app.focusfence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keeps docs/audit.md true, and proves the promises on it that are about the manifest and the VPN's routes. */
class AuditPageTest {
    private val page = File("../docs/audit.md").readText()
    private val manifest = File("src/main/AndroidManifest.xml").readText()

    @Test fun everyFileAndTestItNamesExists() {
        val files = listOf("src", "../server/src", "../docs").flatMap { d -> File(d).walkTopDown().filter { it.isFile }.map { it.name } }.toSet()
        val named = Regex("`([A-Za-z_]+\\.(?:kt|xml|md))`").findAll(page).map { it.groupValues[1] } +
            Regex("`([A-Za-z]+Test)`").findAll(page).map { it.groupValues[1] + ".kt" }
        assertTrue("found no names, is the pattern right?", named.count() > 30)
        assertEquals(emptyList<String>(), named.filter { it !in files }.distinct().toList())
    }

    @Test fun backupAndTransferAreOff() {
        assertTrue("android:allowBackup=\"false\"" in manifest)
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        for (part in listOf("cloud-backup", "device-transfer")) {
            val body = rules.substringAfter("<$part>").substringBefore("</$part>")
            for (domain in listOf("root", "file", "database", "sharedpref", "external")) assertTrue("$part $domain", "<exclude domain=\"$domain\" path=\".\" />" in body)
            assertTrue("include" !in body)
        }
    }

    @Test fun theDeviceAdminAsksForNoPowers() {
        val xml = File("src/main/res/xml/device_admin.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        assertTrue(Regex("<uses-policies\\s*/>").containsMatchIn(xml))
    }

    /** The whole privacy and battery case: nothing but DNS may ever be routed into the app. */
    @Test fun onlyTheTwoDnsAddressesAreRouted() {
        val routes = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> Regex("\\.addRoute\\(([^)]*)\\)").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertEquals(setOf("VPN4_DNS, 32", "VPN6_DNS, 128"), routes)
    }

    @Test fun onlyWhatAndroidRequiresIsOpenToOtherApps() {
        val open = Regex("<(?:activity|service|receiver|provider)\\b[^>]*>").findAll(manifest).map { it.value }
            .filter { "android:exported=\"true\"" in it }.associate { tag ->
                Regex("android:name=\"([^\"]+)\"").find(tag)!!.groupValues[1] to Regex("android:permission=\"([^\"]+)\"").find(tag)?.groupValues?.get(1)
            }
        assertEquals(mapOf(
            ".MainActivity" to null, // the launcher icon
            ".LinkActivity" to null, // invite links
            ".vpn.AutoStartReceiver" to null, // only Android can send its two broadcasts
            ".admin.FocusFenceAdminReceiver" to "android.permission.BIND_DEVICE_ADMIN",
            ".vpn.DnsVpnService" to "android.permission.BIND_VPN_SERVICE",
        ), open)
    }
}
