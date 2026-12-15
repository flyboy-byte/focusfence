package app.focusfence

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import app.focusfence.databinding.ActivityPartnerScreenBinding
import app.focusfence.ui.JoinForm

/** Join someone (plan 29 A): the + on the partner screen, and an invite link opened on a phone that isn't protected itself. */
class PartnerJoinActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityPartnerScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = ""
        binding.toolbar.setNavigationOnClickListener { finish() }
        val pad = (16 * resources.displayMetrics.density).toInt()
        val form = JoinForm(this, intent.getStringExtra(AccountabilityFragment.EXTRA_INVITE)) {
            // The partner screen shows "waiting for their phone", then their week: nothing else to open.
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        }
        binding.partnerScreen.addView(NestedScrollView(this).apply {
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, 0, pad, pad * 2); addView(form.view) })
        })
    }
}
