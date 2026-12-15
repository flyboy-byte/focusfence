package app.focusfence.dns

/**
 * Which copy of a block list the filter reads. The adult and bypass lists ship inside the app, so a fresh install
 * filters with no network at all; a downloaded copy (only possible once list downloads are on) replaces the built-in one
 * only if it is newer than the installed app, so an app update's fresher snapshot is never hidden by an old download.
 */
object ListSource {
    fun useDownloaded(downloadedAt: Long?, appUpdatedAt: Long, hasBuiltIn: Boolean): Boolean = when {
        downloadedAt == null -> false
        !hasBuiltIn -> true
        else -> downloadedAt >= appUpdatedAt
    }
}
