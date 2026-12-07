package app.focusfence.update

import android.content.Context
import app.focusfence.dns.UpdateCheck

/** The F-Droid build never installs anything itself (see [Updates]); this keeps Home's banner code compiling. */
object Installer {
    sealed class State {
        object Idle : State()
        data class Downloading(val done: Long, val total: Long) : State()
        object Verifying : State()
        object Confirming : State()
        data class Failed(val message: String) : State()
        object Moved : State()
    }

    val state: State = State.Idle
    val version: String? = null
    val busy: Boolean get() = false

    fun observe(l: (State) -> Unit) { l(state) }
    fun stopObserving(l: (State) -> Unit) {}
    fun start(context: Context, offer: UpdateCheck.Offer) {}
    fun reset() {}
}

/** Nothing installs here, so there is never anything to say. */
object UpdateText {
    fun status(c: Context, s: Installer.State): String = ""
}
