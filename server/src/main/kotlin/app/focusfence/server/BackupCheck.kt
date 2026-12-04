package app.focusfence.server

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Whether a copy of the data folder could be restored: every file the server would read is parsed. Reads only, so it
 * is safe on a backup or on the live folder. Prints counts and file names, never contents.
 */
object BackupCheck {
    private val json = Json { ignoreUnknownKeys = true }

    data class Result(val devices: Int, val groups: Int, val reports: Int, val bad: List<String>) {
        val ok: Boolean get() = bad.isEmpty() && devices > 0
    }

    fun check(root: File): Result {
        val bad = ArrayList<String>()
        fun <T> read(f: File, parse: (String) -> T): T? = runCatching { parse(f.readText()) }.getOrElse {
            bad += f.relativeTo(root).path
            null
        }
        val deviceFiles = File(root, "devices").listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        val devices = deviceFiles.count { f -> read(f) { json.decodeFromString(Store.Device.serializer(), it) } != null }
        val groups = File(root, "groups").listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .count { f -> read(f) { json.decodeFromString(Store.Group.serializer(), it) } != null }
        var reports = 0
        for (f in File(root, "devices").listFiles { f -> f.name.endsWith(".reports.jsonl") }.orEmpty()) {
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
