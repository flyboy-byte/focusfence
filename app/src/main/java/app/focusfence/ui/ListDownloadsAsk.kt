package app.focusfence.ui

import android.content.Context
import app.focusfence.R
import app.focusfence.data.ListDownloads
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The one question before the app fetches block lists: what is fetched, from where, and that it can be turned off. */
object ListDownloadsAsk {
    fun show(context: Context, onTurnedOn: () -> Unit, onDeclined: () -> Unit = {}) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.lists_ask_title)
            .setMessage(R.string.lists_ask_body)
            .setNegativeButton(R.string.lists_ask_no) { _, _ -> onDeclined() }
            .setPositiveButton(R.string.lists_ask_yes) { _, _ ->
                ListDownloads.setOn(context, true)
                onTurnedOn()
            }
            .setOnCancelListener { onDeclined() }
            .show()
    }
}
