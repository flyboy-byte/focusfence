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

    @Test
    fun cliFailsForMissingArgumentsAndMissingOrCorruptData() {
        val output = mutableListOf<String>()
        fun run(vararg args: String) = BackupCheck.command(args.toList(), output::add)
        assertEquals(2, run())
        assertEquals(2, run(dir.path, "extra"))
        assertEquals(1, run(File(dir, "missing").path))
        val store = Store(dir)
        val id = store.createDevice("synthetic-key", now).id
        assertEquals(0, run(dir.path))
        File(dir, "devices/$id.json").writeText("{truncated")
        assertEquals(1, run(dir.path))
        assertEquals("NOT a usable backup", output.last())
    }

    @Test
    fun aFileInPlaceOfTheGroupsDirectoryIsReported() {
        val store = Store(dir)
        store.createDevice("synthetic-key", now)
        val groups = File(dir, "groups")
        if (groups.exists()) assertTrue(groups.delete())
        groups.writeText("not a directory")
        assertEquals(listOf("groups"), BackupCheck.check(dir).bad)
    }
}
