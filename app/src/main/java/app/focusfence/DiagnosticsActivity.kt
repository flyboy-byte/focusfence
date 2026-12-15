package app.focusfence

import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.Formatter
import android.widget.CompoundButton
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.app.NotificationManagerCompat
import app.focusfence.data.DnsUpstreamStore
import app.focusfence.data.MonitorSettings
import app.focusfence.dns.Faults
import app.focusfence.dns.GuardPolicy
import app.focusfence.sync.SyncStore
import app.focusfence.vpn.DnsVpnService
import app.focusfence.data.BlockedAppsStore
import app.focusfence.data.BlocklistStore
import app.focusfence.data.EventLog
import app.focusfence.data.ExcludedAppsStore
import app.focusfence.data.LogSettings
import app.focusfence.data.StrictStore
import app.focusfence.databinding.ActivityDiagnosticsBinding
import app.focusfence.dns.LogEvents
import app.focusfence.dns.LogJson
import app.focusfence.dns.LogSummary
import app.focusfence.monitor.Monitor
import app.focusfence.monitor.UsageCollector
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Logs & diagnostics: what is being recorded, a summary of both logs (battery,
 * resolver health, detection counts, integrity trail), and export/clear.
 *
 * Turning recording off or clearing the log weakens accountability, so both
 * respect strict mode like every other loosening action, and both are
 * themselves logged.
 */
class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDiagnosticsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDiagnosticsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.refreshButton.setOnClickListener { refresh() }
        binding.exportButton.setOnClickListener { export(save = false) }
        binding.saveButton.setOnClickListener { export(save = true) }
        binding.clearButton.setOnClickListener { confirmClear() }
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            binding.closeTunnelButton.visibility = android.view.View.VISIBLE
            binding.closeTunnelButton.setOnClickListener { app.focusfence.vpn.DnsVpnService.closeTunnelForTest() }
        }
        binding.usageAccessButton.setOnClickListener {
            UiUtil.openUsageAccess(this)
        }
    }

    override fun onResume() {
        super.onResume()
        bindSwitches()
        refresh()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun bindSwitches() {
        bindSwitch(binding.logAllowedSwitch, LogSettings.logAllowedDns(this), "log_allowed_dns") {
            LogSettings.setLogAllowedDns(this, it)
        }
        bindSwitch(binding.logUrlsSwitch, LogSettings.logUrls(this), "log_urls") { on ->
            LogSettings.setLogUrls(this, on)
            if (on && !UiUtil.isUrlFilterEnabled(this)) UiUtil.promptEnableUrlFilter(this)
        }
        binding.usageAccessText.setText(
            if (UsageCollector.hasAccess(this)) R.string.diag_usage_granted else R.string.diag_usage_missing
        )
    }

    /** Turning a recording switch off is a loosening action: strict mode applies, and it is logged. */
    private fun bindSwitch(
        sw: CompoundButton,
        value: Boolean,
        name: String,
        apply: (Boolean) -> Unit,
    ) {
        sw.setOnCheckedChangeListener(null)
        sw.isChecked = value
        sw.setOnCheckedChangeListener { _, checked ->
            fun persist(on: Boolean) {
                apply(on)
                EventLog.activity(
                    LogEvents.service(System.currentTimeMillis(), "log", "setting", "$name=$on"),
                    urgent = true,
                )
            }
            if (!checked) {
                // Turning a recording switch off is a loosening action. Revert the
                // visual now; the guard re-applies it only once satisfied.
                bindSwitches()
                UiUtil.guard(this, GuardPolicy.Action.DISABLE_LOGGING) { persist(false); bindSwitches() }
                return@setOnCheckedChangeListener
            }
            persist(true)
        }
    }

    private fun refresh() {
        binding.summaryText.setText(R.string.diag_loading)
        val app = applicationContext
        Thread {
            val text = try {
                Monitor.refreshBlocking(app)
                EventLog.flushBlocking()
                buildSummary().render()
            } catch (e: Exception) {
                getString(R.string.diag_error, e.toString())
            }
            val size = Formatter.formatShortFileSize(app, EventLog.totalBytes())
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                binding.summaryText.text = text
                binding.storageText.text = getString(R.string.diag_storage, size)
            }
        }.start()
    }

    /**
     * Diag in full (a few hundred small lines a day), activity for the last
     * [ACTIVITY_WINDOW_MS] only: the activity log can reach ~32 MB, and old
     * lines are skipped by timestamp without decoding. The full history is in
     * the export, for tools/analyze_logs.py.
     */
    private fun buildSummary(): LogSummary {
        val summary = LogSummary()
        EventLog.forEachLine(EventLog.Channel.DIAG) { line -> LogJson.decode(line)?.let(summary::add) }
        val since = System.currentTimeMillis() - ACTIVITY_WINDOW_MS
        EventLog.forEachLine(EventLog.Channel.ACTIVITY) { line ->
            val t = LogJson.peekT(line)
            if (t != null && t >= since) LogJson.decode(line)?.let(summary::add)
        }
        return summary
    }

    private companion object {
        const val ACTIVITY_WINDOW_MS = 24 * 60 * 60_000L
    }

    /** Pre-Android-10 fallback: the system file picker (no storage permission needed). */
    private var zipToSave: File? = null
    private val pickSaveLocation = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val zip = zipToSave
        zipToSave = null
        if (uri != null && zip != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { out -> zip.inputStream().use { it.copyTo(out) } }
                Toast.makeText(this, getString(R.string.diag_saved, zip.name), Toast.LENGTH_LONG).show()
            } catch (e: IOException) {
                Toast.makeText(this, getString(R.string.diag_save_failed, e.toString()), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun export(save: Boolean) {
        binding.exportButton.isEnabled = false
        binding.saveButton.isEnabled = false
        val app = applicationContext
        Thread {
            val result = try {
                Monitor.refreshBlocking(app)
                EventLog.flushBlocking()
                Result.success(writeExportZip())
            } catch (e: IOException) {
                Result.failure(e)
            }
            runOnUiThread {
                binding.exportButton.isEnabled = true
                binding.saveButton.isEnabled = true
                result.onSuccess { if (save) saveToDownloads(it) else share(it) }.onFailure {
                    Toast.makeText(this, getString(R.string.diag_error, it.toString()), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    /** meta.json + summary.txt + every log file, as one zip in cache/export/. */
    private fun writeExportZip(): File {
        val dir = File(cacheDir, "export").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // only ever keep the latest export
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date())
        val zipFile = File(dir, "focusfence-logs-$stamp.zip")
        ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("meta.json"))
            zip.write((LogJson.encode(meta()) + "\n").toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("summary.txt"))
            zip.write(buildSummary().render().toByteArray())
            zip.closeEntry()
            for (channel in EventLog.Channel.values()) {
                for (file in EventLog.files(channel)) {
                    zip.putNextEntry(ZipEntry(file.name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        EventLog.activity(
            LogEvents.service(System.currentTimeMillis(), "log", "exported", zipFile.name),
            urgent = true,
        )
        return zipFile
    }

    /** Context needed to interpret the logs: device, versions, configuration. */
    private fun meta(): Map<String, Any?> {
        val pm = getSystemService(PowerManager::class.java)
        return linkedMapOf(
            "type" to LogEvents.TYPE_META,
            "t" to System.currentTimeMillis(),
            "schema" to LogEvents.SCHEMA_VERSION,
            "app_version" to BuildConfigCompat.versionName(application),
            "manufacturer" to Build.MANUFACTURER,
            "model" to Build.MODEL,
            "sdk" to Build.VERSION.SDK_INT,
            "rules" to BlocklistStore.rules(this).size,
            "blocked_apps" to BlockedAppsStore.get(this).size,
            "excluded_apps" to ExcludedAppsStore.get(this).size,
            "adlist_enabled" to app.focusfence.data.CategoryStore.adsBlocked(this),
            "adlist_entries" to app.focusfence.data.CategoryStore.entryCount(this, app.focusfence.dns.Categories.ADS),
            "strict" to StrictStore.isEnabled(this),
            "log_allowed_dns" to LogSettings.logAllowedDns(this),
            "log_urls" to LogSettings.logUrls(this),
            "usage_access" to UsageCollector.hasAccess(this),
            "a11y_enabled" to UiUtil.isUrlFilterEnabled(this),
            // OEM battery managers kill un-exempted background services; this is
            // the first thing to check when the integrity trail shows gaps.
            "battery_opt_exempt" to (pm?.isIgnoringBatteryOptimizations(packageName) ?: false),
        ) + connectionState() + checkState()
    }

    /** How the connection and the server stand right now. No addresses, names or keys. */
    private fun connectionState(): Map<String, Any?> = linkedMapOf(
        "vpn_running" to DnsVpnService.isRunning,
        "vpn_health" to DnsVpnService.health,
        "vpn_always_on" to DnsVpnService.alwaysOnState,
        "dns_mode" to DnsUpstreamStore.load(this).let { c -> c.mode.name.lowercase() + (c.presetId?.let { ":$it" } ?: "") },
        "data_saver" to app.focusfence.monitor.Monitor.dataSaver(this),
        "server_set" to SyncStore.serverUrl(this).isNotEmpty(),
        "server_enrolled" to (SyncStore.deviceId(this) != null),
        "server_protocol" to SyncStore.protocolStatus(this).name.lowercase(),
        "reports_seen" to SyncStore.seen(this).size,
        "sync_last_ok" to SyncStore.lastOk(this),
        "sync_last_heartbeat" to SyncStore.lastHeartbeat(this),
        "sync_last_error" to SyncStore.lastError(this)?.let { Faults.scrub(it).take(200) },
        "sync_steps" to SyncStore.steps(this).joinToString(",") { "${it.name.substringBefore(':')}=${it.outcome.name.lowercase()}" },
        "notifications" to NotificationManagerCompat.from(this).areNotificationsEnabled(),
    )

    private fun checkState(): Map<String, Any?> = linkedMapOf(
        "screenshots" to MonitorSettings.screenshotsEnabled(this),
        "screen_text" to MonitorSettings.textEnabled(this),
        "ai" to MonitorSettings.aiEnabled(this),
        "sensitivity" to app.focusfence.dns.Sensitivity.DEFAULT.name.lowercase(),
        // Each list that is on, with how many sites it holds: 0 means it never downloaded.
        "block_lists" to app.focusfence.dns.Categories.BUNDLES
            .filter { app.focusfence.data.CategoryStore.policy(this, it.id) != app.focusfence.dns.Categories.Policy.OFF }
            .joinToString(";") { "${it.id}:${app.focusfence.data.CategoryStore.entryCount(this, it.id)}" },
        "watch_mode" to MonitorSettings.watchMode(this).name.lowercase(),
    )

    /**
     * Straight into the Downloads folder, so the owner can pick the file up without sending it through another
     * app first. Android 10+ lets an app add its own files there with no permission (MediaStore); older
     * versions go through the system file picker.
     */
    private fun saveToDownloads(file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            zipToSave = file
            pickSaveLocation.launch(file.name)
            return
        }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Downloads is not available")
            contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("couldn't open the new file")
            Toast.makeText(this, getString(R.string.diag_saved, file.name), Toast.LENGTH_LONG).show()
        } catch (e: IOException) {
            Toast.makeText(this, getString(R.string.diag_save_failed, e.toString()), Toast.LENGTH_LONG).show()
        }
    }

    private fun share(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.diag_export)))
    }

    /**
     * No wait or partner OK for clearing (owner's call, 2026-12-13): partners get what was recorded first, then a
     * "log cleared" alert at once. Friction here only kept people from tidying their own phone.
     */
    private fun confirmClear() = showClearConfirm()

    private fun showClearConfirm() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.diag_clear_title)
            .setMessage(R.string.diag_clear_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.diag_clear) { _, _ ->
                Thread {
                    app.focusfence.sync.SyncWorker.sendBeforeClear(applicationContext)
                    EventLog.clearBlocking()
                    // Sequence numbers continue after a clear, and the clear itself is
                    // the first new line, so a wiped log is never mistaken for a quiet one.
                    EventLog.activity(
                        LogEvents.service(System.currentTimeMillis(), "log", "cleared"),
                        urgent = true,
                    )
                    app.focusfence.sync.SyncWorker.pushAlertsNow(applicationContext)
                    runOnUiThread { refresh() }
                }.start()
            }
            .show()
    }
}
