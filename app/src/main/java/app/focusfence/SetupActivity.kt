package app.focusfence

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.focusfence.databinding.ActivitySetupBinding
import app.focusfence.dns.SetupStatus
import app.focusfence.ui.SetupRows

/**
 * The Guide (plan 25 item 5): one line ("5 of 7 on"), the same On/Off list first run ends with ([SetupRows], from
 * `dns/SetupStatus`), each Off row with one button to where it is fixed, then how it all works. Nothing is forced: every
 * piece is independent, and with all of them off Focus Fence is the same light on-device blocker. This screen only reads
 * settings and opens other screens; it changes nothing itself.
 */
class SetupActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySetupBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySetupBinding.inflate(layoutInflater) // a plain scroll-view skeleton
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setTitle(R.string.help_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.title = getString(R.string.help_title)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val c = binding.content
        c.removeAllViews()
        val rows = SetupRows.current(this)
        c.addView(text(SetupRows.header(this, rows), top = 0, style = com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall))
        c.addView(text(getString(if (SetupStatus.allOn(rows)) R.string.setup_all_on else R.string.setup_intro), top = 4,
            style = com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, muted = true))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        SetupRows.bind(list, rows) { SetupRows.openScreen(this, it) }
        c.addView(list)
        c.addView(text(getString(R.string.setup_footnote), top = 12, style = com.google.android.material.R.style.TextAppearance_Material3_BodySmall, muted = true))
        // One guide (redesign step 5): what used to be the separate Help screen follows the list.
        c.addView(section(R.string.setup_section_how))
        for (page in HelpContent.PAGES) {
            c.addView(text(getString(page.titleRes), top = 16, style = com.google.android.material.R.style.TextAppearance_Material3_TitleMedium))
            c.addView(text(androidx.core.text.HtmlCompat.fromHtml(getString(page.bodyRes), androidx.core.text.HtmlCompat.FROM_HTML_MODE_COMPACT), top = 6))
        }
    }

    private fun section(title: Int) = text(getString(title), top = 24,
        style = com.google.android.material.R.style.TextAppearance_Material3_TitleSmall, color = attr(androidx.appcompat.R.attr.colorPrimary))

    private fun attr(id: Int): Int = com.google.android.material.color.MaterialColors.getColor(binding.root, id)

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun text(s: CharSequence, top: Int = 8, style: Int = com.google.android.material.R.style.TextAppearance_Material3_BodyMedium,
                     muted: Boolean = false, color: Int? = null) = TextView(this).apply {
        text = s
        androidx.core.widget.TextViewCompat.setTextAppearance(this, style)
        setPadding(0, dp(top), 0, 0)
        if (color != null) setTextColor(color)
        else if (muted) setTextColor(attr(com.google.android.material.R.attr.colorOnSurfaceVariant))
    }
}
