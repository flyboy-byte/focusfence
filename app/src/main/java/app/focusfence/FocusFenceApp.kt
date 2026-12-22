package app.focusfence

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.provider.Settings
import app.focusfence.data.EventLog
import app.focusfence.dns.LogEvents
import app.focusfence.monitor.Monitor
import com.google.android.material.color.DynamicColors

class FocusFenceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Material You: derive the palette from the user's wallpaper on Android 12+;
        // older devices keep the static Material 3 theme.
        // Only for the wallpaper theme (plan 25): the fixed themes bring their own colours.
        DynamicColors.applyToActivitiesIfAvailable(
            this,
            com.google.android.material.color.DynamicColorsOptions.Builder()
                .setPrecondition { _, _ -> app.focusfence.ui.ThemeStore.current(this) == app.focusfence.ui.AppTheme.WALLPAPER }
                .build(),
        )

        EventLog.init(this)
        app.focusfence.data.ConnectionLog.init(this)
        app.focusfence.monitor.ProcessFaults.installCrashHandler()
        logStartup()
        app.focusfence.monitor.ProcessFaults.logPastExits(this)
        app.focusfence.monitor.UserSwitchWatch.start(this)
        Monitor.checkIntegrityAsync(this)
        Monitor.checkAfterStartup(this)
        app.focusfence.data.PartnerReset.runOnce(this)
        app.focusfence.sync.Sync.schedule(this)
        app.focusfence.update.Updates.schedule(this)
        app.focusfence.data.AdListMove.runOnce(this)
        app.focusfence.data.ListRefresh.schedule(this)
        app.focusfence.sync.Api.onServerProtocol = { base, level, oldest ->
            // Only our own server: an app partner's report may live on someone else's.
            if (base.trimEnd('/') == app.focusfence.sync.SyncStore.serverUrl(this).trimEnd('/')) {
                app.focusfence.sync.SyncStore.setServerProtocol(this, level, oldest)
            }
        }
        watchForeground()
        // Managed mode was removed (D-028): undo anything an older version set on a device-owner phone.
        app.focusfence.admin.DeviceAdmin.clearLegacyPoliciesOnce(this)
    }

    /**
     * "Launching" the app, for the update check. The VPN service keeps this process alive, so a cold start is rare
     * and MainActivity usually survives a trip to another app: neither one means "the owner opened the app". What
     * does is the first of our screens becoming visible after none were, so count started activities. A rotation
     * stops and restarts a screen without leaving the app, so it doesn't count; neither does moving between our
     * own screens.
     */
    private fun watchForeground() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            private var rotating = false
            override fun onActivityStarted(a: Activity) {
                app.focusfence.ui.EdgeToEdge.pad(a)
                if (started == 0) app.focusfence.monitor.UserSwitchWatch.onScreenShown(a)
                if (started++ == 0 && !rotating) app.focusfence.update.Updates.launched()
                rotating = false
            }
            override fun onActivityStopped(a: Activity) {
                started--
                rotating = a.isChangingConfigurations
            }
            /** The theme version each open screen was built with (see [app.focusfence.ui.ThemeStore.version]). */
            private val built = java.util.WeakHashMap<Activity, Int>()

            override fun onActivityPreCreated(a: Activity, b: Bundle?) {
                // Before the screen inflates anything, so every view gets the theme's colours. Wallpaper keeps the base theme.
                app.focusfence.ui.ThemeStore.current(a).style?.let { a.setTheme(it) }
                built[a] = app.focusfence.ui.ThemeStore.version
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {
                // A theme picked on another screen: rebuild this one the next time it is shown.
                val v = built[a]
                if (v != null && v != app.focusfence.ui.ThemeStore.version) a.recreate()
            }
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    /**
     * Every process start is logged, plus reboots and app version changes seen
     * since the last start. A process start means anything buffered in memory
     * by the previous process may be gone; recording it keeps that visible.
     */
    private fun logStartup() {
        val now = System.currentTimeMillis()
        val prefs = EventLog.prefs()
        val bootCount = try {
            Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (e: SecurityException) {
            -1
        }
        val version = BuildConfigCompat.versionName(this)
        val lastBoot = prefs.getInt(KEY_BOOT_COUNT, -1)
        val lastVersion = prefs.getString(KEY_VERSION, null)

        EventLog.activity(
            LogEvents.service(now, "app", "process_start", "boot=$bootCount,version=$version"),
            urgent = true,
        )
        if (bootCount >= 0 && lastBoot >= 0 && bootCount != lastBoot) {
            EventLog.activity(LogEvents.service(now, "device", "rebooted", "boot=$bootCount"), urgent = true)
        }
        if (lastVersion != null && lastVersion != version) {
            EventLog.activity(
                LogEvents.service(now, "app", "updated", "from=$lastVersion,to=$version"),
                urgent = true,
            )
        }
        prefs.edit().putInt(KEY_BOOT_COUNT, bootCount).putString(KEY_VERSION, version).apply()
    }

    private companion object {
        const val KEY_BOOT_COUNT = "boot_count"
        const val KEY_VERSION = "app_version"
    }
}

/** Version name without depending on the generated BuildConfig (disabled by default in AGP 8). */
object BuildConfigCompat {
    fun versionName(app: Application): String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }
}
