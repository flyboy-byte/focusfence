package app.focusfence.data

import android.content.Context

/**
 * The one switch for block-list downloads. Off by default: until the owner turns it on, the app opens no connection to
 * fetch lists (the adult and bypass lists are built in). Everything that downloads a list asks here first
 * ([CategoryStore.download] refuses when off, so a new caller can't forget).
 */
object ListDownloads {
    private const val KEY = "list_downloads"

    fun isOn(context: Context): Boolean = BlocklistStore.prefs(context).getBoolean(KEY, false)

    fun setOn(context: Context, on: Boolean) {
        BlocklistStore.prefs(context).edit().putBoolean(KEY, on).apply()
        ListRefresh.schedule(context) // starts the weekly refresh, or cancels it
    }
}
