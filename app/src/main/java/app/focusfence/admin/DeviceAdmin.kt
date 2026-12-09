package app.focusfence.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.util.Log
import app.focusfence.data.EventLog
import app.focusfence.dns.LogEvents

/**
 * Uninstall protection: device admin with no policies (Ever Accountable's model). While active, Android won't
 * uninstall the app until admin is turned off first; [FocusFenceAdminReceiver] logs every step.
 *
 * Device owner ("managed mode": Private DNS strategy, always-on VPN, settings lock, app suspension, network logging)
 * was removed on 2026-11-24. [relinquish] stays so a phone provisioned by an older version can leave it cleanly,
 * undoing every policy those versions could have set.
 */
object DeviceAdmin {

    private const val TAG = "FocusFenceAdmin"

    fun component(context: Context) = ComponentName(context, FocusFenceAdminReceiver::class.java)

    private fun dpm(context: Context): DevicePolicyManager? =
        context.getSystemService(DevicePolicyManager::class.java)

    fun isAdminActive(context: Context): Boolean =
        dpm(context)?.isAdminActive(component(context)) == true

    fun isDeviceOwner(context: Context): Boolean =
        dpm(context)?.isDeviceOwnerApp(context.packageName) == true

    /**
     * Android's own device-admin page, where protection is turned off (the app has no button for it: Android already
     * has one, and the receiver records the change). There is no public intent for the page, so try the settings
     * class, then the security page.
     */
    fun openAndroidPage(context: Context) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val tries = listOf(
            Intent().setClassName("com.android.settings", "com.android.settings.DeviceAdminSettings").addFlags(flags),
            Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS).addFlags(flags),
        )
        for (i in tries) if (runCatching { context.startActivity(i) }.isSuccess) return
    }

    private const val KEY_LEGACY_CLEANED = "legacy_owner_cleaned"
    private const val KEY_OLD_SUSPENDED = "suspended_packages"

    /**
     * Undoes every policy the old managed mode could have left behind (stuck strict Private DNS, an always-on VPN that
     * brings the tunnel straight back, locked settings, suspended apps, network logging). Device ownership itself is
     * kept: leaving it is the owner's choice on the Uninstall protection screen. Safe to call repeatedly.
     */
    fun clearLegacyPolicies(context: Context) {
        val dpm = dpm(context) ?: return
        if (!dpm.isDeviceOwnerApp(context.packageName)) return
        val admin = component(context)
        try {
            runCatching { dpm.setNetworkLoggingEnabled(admin, false) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching { dpm.setGlobalPrivateDnsModeOpportunistic(admin) }
            runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
            runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_VPN) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_PRIVATE_DNS) }
            }
            val prefs = app.focusfence.data.BlocklistStore.prefs(context)
            val suspended = prefs.getStringSet(KEY_OLD_SUSPENDED, emptySet()).orEmpty()
            if (suspended.isNotEmpty()) runCatching { dpm.setPackagesSuspended(admin, suspended.toTypedArray(), false) }
            prefs.edit().remove(KEY_OLD_SUSPENDED).apply()
        } catch (e: SecurityException) {
            Log.w(TAG, "legacy policy cleanup refused", e)
        }
    }

    /** Once per install, on a phone an older version made device owner. */
    fun clearLegacyPoliciesOnce(context: Context) {
        val prefs = app.focusfence.data.BlocklistStore.prefs(context)
        if (prefs.getBoolean(KEY_LEGACY_CLEANED, false) || !isDeviceOwner(context)) return
        clearLegacyPolicies(context)
        EventLog.activity(LogEvents.service(System.currentTimeMillis(), "admin", "legacy_cleared"), urgent = true)
        prefs.edit().putBoolean(KEY_LEGACY_CLEANED, true).apply()
    }

    /** Leaves device ownership set up by an older version, clearing everything it may have set. Never bricks. */
    fun relinquish(context: Context): Boolean {
        val dpm = dpm(context) ?: return false
        if (!dpm.isDeviceOwnerApp(context.packageName)) return false
        return try {
            clearLegacyPolicies(context)
            EventLog.activity(LogEvents.service(System.currentTimeMillis(), "admin", "relinquish", "device_owner"), urgent = true)
            dpm.clearDeviceOwnerApp(context.packageName)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "relinquish refused", e)
            false
        }
    }
}
