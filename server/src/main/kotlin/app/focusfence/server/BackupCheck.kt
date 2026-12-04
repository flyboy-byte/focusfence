package app.focusfence.server

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Structural checks for the data files listed below. Reads only, so it is safe on a backup or on the live folder.
 * Prints counts and file names, never contents. A successful check still needs a restore drill.
 */
object BackupCheck {
    private val json = Json { ignoreUnknownKeys = true }

    data class Result(val devices: Int, val groups: Int, val reports: Int, val bad: List<String>) {
        val ok: Boolean get() = bad.isEmpty() && devices > 0
    }

    /** Exit status for `admin verify-backup <folder>`. */
    fun command(args: List<String>, out: (String) -> Unit): Int {
        if (args.size != 1 || args.single().isBlank()) {
            out("usage: admin verify-backup <folder>")
            return 2
        }
        val result = check(File(args.single()))
        out("${result.devices} phones, ${result.groups} groups, ${result.reports} report slices")
        result.bad.forEach { out("unreadable: $it") }
        out(if (result.ok) "Backup files passed the structural check." else "NOT a usable backup")
        return if (result.ok) 0 else 1
    }

    fun check(root: File): Result {
        val bad = ArrayList<String>()
        fun <T> read(f: File, parse: (String) -> T): T? = runCatching { parse(f.readText()) }.getOrElse {
            bad += f.relativeTo(root).path
            null
        }
        fun files(folder: String, required: Boolean = false): List<File> {
            val dir = File(root, folder)
            if (!required && !dir.exists()) return emptyList()
            return dir.listFiles()?.toList() ?: emptyList<File>().also { bad += folder }
        }
        val deviceDir = files("devices", required = true)
        val deviceFiles = deviceDir.filter { it.name.endsWith(".json") }
        val devices = deviceFiles.count { f -> read(f) { json.decodeFromString(Store.Device.serializer(), it) } != null }
        val groups = files("groups").filter { it.name.endsWith(".json") }
            .count { f -> read(f) { json.decodeFromString(Store.Group.serializer(), it) } != null }
        var reports = 0
        for (f in deviceDir.filter { it.name.endsWith(".reports.jsonl") }) {
            reports += read(f) { text ->
                text.lineSequence().filter { it.isNotBlank() }.map { json.decodeFromString(Store.SealedReport.serializer(), it) }.count()
            } ?: 0
        }
        File(root, "outbox.json").takeIf { it.exists() }?.let { f ->
            read(f) { json.decodeFromString(ListSerializer(Outbox.MailJob.serializer()), it) }
        }
        runCatching { EnrollCodes(File(root, "codes.json")).list() }
            .onFailure { bad += "codes.json" }
        return Result(devices, groups, reports, bad.sorted())
    }
}
