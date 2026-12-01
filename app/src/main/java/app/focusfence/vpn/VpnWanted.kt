package app.focusfence.vpn

import android.content.Context
import app.focusfence.dns.VpnRevive

/**
 * Whether the owner wants the filter running. Set when the tunnel is established, cleared only by an accepted
 * stop from the owner. An app update or a reboot kills the tunnel without anyone choosing that, and unless
 * Android's Always-on VPN is set nothing else brings it back: the switch simply stays off until the app is opened
 * (seen after several past updates). [AutoStartReceiver] reads this. Its own prefs file, so no rules listener fires.
 */
object VpnWanted {
    private const val FILE = "focusfence_vpn_state"
    private const val KEY = "wanted"
    private const val KEY_REVOKED = "revoked"
    private const val KEY_OFF_SINCE = "off_since"
    private const val KEY_LAST_TRY = "last_try"
    private const val KEY_LAST_TOLD = "last_told"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun get(context: Context): Boolean = prefs(context).getBoolean(KEY, false)

    fun set(context: Context, wanted: Boolean) {
        prefs(context).edit().putBoolean(KEY, wanted).apply()
    }

    /**
     * Disconnected from outside the app (Android's VPN settings, or another VPN taking over). The filter is still
     * wanted, so partners keep hearing that it is off, but nothing starts it behind the owner's back.
     */
    fun revoked(context: Context): Boolean = prefs(context).getBoolean(KEY_REVOKED, false)

    fun setRevoked(context: Context, revoked: Boolean) {
        prefs(context).edit().putBoolean(KEY_REVOKED, revoked).apply()
    }

    fun reviveState(context: Context): VpnRevive.State = prefs(context).let {
        VpnRevive.State(it.getLong(KEY_OFF_SINCE, 0), it.getLong(KEY_LAST_TRY, 0), it.getLong(KEY_LAST_TOLD, 0))
    }

    fun setReviveState(context: Context, s: VpnRevive.State) {
        prefs(context).edit()
            .putLong(KEY_OFF_SINCE, s.offSince).putLong(KEY_LAST_TRY, s.lastTry).putLong(KEY_LAST_TOLD, s.lastTold)
            .apply()
    }
}
