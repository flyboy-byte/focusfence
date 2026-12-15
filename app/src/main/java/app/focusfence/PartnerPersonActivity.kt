package app.focusfence

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import app.focusfence.databinding.ActivityPartnerScreenBinding
import app.focusfence.ui.PartnerHomeFragment

/** One person's page, from a tap on their row when the partner screen shows several (plan 29 A). */
class PartnerPersonActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityPartnerScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }
        val id = intent.getStringExtra(PartnerReportActivity.EXTRA_SEEN) ?: return finish()
        if (savedInstanceState == null) supportFragmentManager.beginTransaction().replace(R.id.partnerScreen, PartnerHomeFragment.person(id)).commit()
    }
}
