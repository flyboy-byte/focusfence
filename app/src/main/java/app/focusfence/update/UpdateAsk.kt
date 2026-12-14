package app.focusfence.update

import android.view.LayoutInflater
import android.view.ViewGroup
import app.focusfence.databinding.ViewUpdateAskBinding

/** The one-time "check for updates?" card: two buttons of the same weight, and either answer ends it. */
object UpdateAsk {
    fun show(parent: ViewGroup, onAnswered: () -> Unit) {
        val b = ViewUpdateAskBinding.inflate(LayoutInflater.from(parent.context), parent, true)
        fun answer(on: Boolean) {
            Updates.setEnabled(parent.context, on)
            parent.removeView(b.root)
            onAnswered()
        }
        b.updateAskYes.setOnClickListener { answer(true) }
        b.updateAskNo.setOnClickListener { answer(false) }
    }
}
