package app.focusfence.server

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupCheckTest {
    private val now = 1_800_000_000_000L
    private val dir = Files.createTempDirectory("ff-backup").toFile()

    @Test
    fun aGoodCopyPassesAndADamagedFileIsNamed() {
        val store = Store(dir)
        val id = store.createDevice("synthetic-key", now).id
        store.saveReport(id, Store.SealedReport(now, now, now, "synthetic"), now)
        BackupCheck.check(dir).let {
            assertTrue(it.ok)
            assertEquals(1 to 1, it.devices to it.reports)
        }
        File(dir, "devices/$id.reports.jsonl").writeText("{half")
        val broken = BackupCheck.check(dir)
        assertFalse(broken.ok)
        assertEquals(listOf("devices/$id.reports.jsonl"), broken.bad)
    }

    @Test
    fun anUnreadableEnrollmentCodeStoreMakesTheCopyUnusable() {
        Store(dir).createDevice("synthetic-key", now)
        File(dir, "codes.json").writeText("{truncated")
        assertEquals(listOf("codes.json"), BackupCheck.check(dir).bad)
    }

    @Test
    fun anEmptyFolderIsNotABackup() = assertFalse(BackupCheck.check(dir).ok)
}
