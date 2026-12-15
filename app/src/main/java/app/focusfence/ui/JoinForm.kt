package app.focusfence.ui

import android.content.Intent
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.focusfence.AccountabilityActivity
import app.focusfence.AccountabilityFragment
import app.focusfence.R
import app.focusfence.dns.InviteLink
import app.focusfence.sync.Accountability
import app.focusfence.sync.SyncStore
import com.google.android.material.R as M
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Joining as a partner, on one page (plan 29 A): the code or link, your name, Join. The server box shows only when a
 * bare code needs one. A group's code and a server's enrollment message are for a phone that's protected too, so those
 * go to the full Partners screen, filled in. [joined] gets the new report's id.
 */
class JoinForm(private val activity: AppCompatActivity, prefill: String?, private val joined: (String) -> Unit) {
    private val board = PartnerBoard(activity, System.currentTimeMillis())
    val view: LinearLayout = board.column()
    private val own = SyncStore.serverUrl(activity)

    private fun input(hint: Int, type: Int, value: String, fill: String? = null): Pair<TextInputLayout, TextInputEditText> {
        val layout = TextInputLayout(activity, null, M.attr.textInputOutlinedStyle)
        val edit = TextInputEditText(layout.context).apply {
            inputType = type; isSingleLine = true; setText(value)
            if (fill != null) setAutofillHints(fill) else importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        layout.hint = activity.getString(hint)
        layout.addView(edit)
        view.addView(layout, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = board.dp(10) })
        return layout to edit
    }

    private val code: TextInputEditText
    private val codeBox: TextInputLayout
    private val server: TextInputEditText
    private val serverBox: TextInputLayout
    private val name: TextInputEditText
    private val join: MaterialButton

    init {
        view.addView(board.text(activity.getString(R.string.ph_join_title), M.attr.textAppearanceHeadlineMedium).apply {
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        })
        view.addView(board.text(activity.getString(R.string.ph_join_intro), M.attr.textAppearanceBodyLarge).apply { setPadding(0, board.dp(8), 0, board.dp(8)) })
        input(R.string.acc_join_code, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, prefill.orEmpty()).let { codeBox = it.first; code = it.second }
        input(R.string.acc_join_server, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, own.removePrefix("https://")).let { serverBox = it.first; server = it.second }
        input(R.string.acc_join_name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
            SyncStore.ownerName(activity), View.AUTOFILL_HINT_NAME).let { name = it.second }
        name.filters = arrayOf(android.text.InputFilter.LengthFilter(60))
        join = (board.wide(activity.getString(R.string.acc_join), true) { submit() } as MaterialButton)
        view.addView(join, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = board.dp(16) })
        view.addView(MaterialButton(activity, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setText(R.string.acc_scan_qr)
            // The camera app reads the code and opens its page, whose button comes back here: no camera permission.
            setOnClickListener {
                runCatching { activity.startActivity(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
                    .onFailure { Toast.makeText(activity, R.string.acc_no_camera, Toast.LENGTH_LONG).show() }
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        view.addView(board.text(activity.getString(R.string.acc_join_scan), M.attr.textAppearanceBodySmall).apply { setPadding(board.dp(8), 0, board.dp(8), 0) })
        code.addTextChangedListener(object : TextWatcher {
            private var formatting = false
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                if (formatting || e == null) return
                val t = e.toString()
                // Only something that looks like a code being typed is reformatted (XXXX-XXXX); links and messages stay.
                if (t.length <= 10 && t.all { it.isLetterOrDigit() || it == '-' || it == ' ' }) {
                    val n = t.uppercase().filter { it.isLetterOrDigit() }.take(8)
                    val f = if (n.length > 4) n.substring(0, 4) + "-" + n.substring(4) else n
                    if (f != t) { formatting = true; e.replace(0, e.length, f); formatting = false }
                }
                refresh()
            }
        })
        refresh()
    }

    private fun refresh() {
        val t = code.text?.toString().orEmpty()
        val parsed = InviteLink.parse(t)
        val bare = parsed == null && InviteLink.normalizeCode(t).length == 8
        serverBox.visibility = if (bare && own.isBlank()) View.VISIBLE else View.GONE
        codeBox.error = null
        codeBox.helperText = when (parsed) {
            is InviteLink.Parsed.Join -> activity.getString(R.string.acc_join_from_link, parsed.server.removePrefix("https://"))
            is InviteLink.Parsed.Server -> activity.getString(R.string.acc_join_is_server, parsed.server.removePrefix("https://"))
            else -> activity.getString(R.string.acc_join_code_help)
        }
    }

    private fun full(text: String) = activity.startActivity(Intent(activity, AccountabilityActivity::class.java).putExtra(AccountabilityFragment.EXTRA_INVITE, text))

    private fun submit() {
        val text = code.text?.toString().orEmpty().trim()
        val parsed = InviteLink.parse(text)
        if (parsed is InviteLink.Parsed.Server) return full(text)
        val linked = parsed as? InviteLink.Parsed.Join
        val bare = linked?.code?.takeIf { it.isNotEmpty() } ?: InviteLink.normalizeCode(text).takeIf { it.length == 8 && parsed == null }
        val srv = if (serverBox.visibility == View.VISIBLE) server.text?.toString().orEmpty() else own
        val me = name.text?.toString().orEmpty()
        val ctx = activity.applicationContext
        join.isEnabled = false
        join.setText(R.string.ph_joining)
        Thread {
            var group = false
            val result = runCatching {
                group = bare != null && runCatching { Accountability.lookup(ctx, bare, linked?.server ?: srv) }.getOrNull()?.kind == "group"
                if (group) null else {
                    val before = SyncStore.seen(ctx).map { it.id }.toSet()
                    Accountability.join(ctx, text, me, srv)
                    SyncStore.seen(ctx).lastOrNull { it.id !in before }?.id ?: SyncStore.seen(ctx).last().id
                }
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                join.isEnabled = true
                join.setText(R.string.acc_join)
                result.onFailure { e ->
                    codeBox.error = if (e is java.io.IOException) activity.getString(R.string.ph_join_offline) else e.message ?: activity.getString(R.string.ph_join_offline)
                }.onSuccess { id ->
                    if (group) full(text) else if (id != null) {
                        code.setText("")
                        // Asked here, where the reason is plain: a partner's whole use of the app is being told.
                        if (android.os.Build.VERSION.SDK_INT >= 33) activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 29)
                        joined(id)
                    }
                }
            }
        }.start()
    }
}
