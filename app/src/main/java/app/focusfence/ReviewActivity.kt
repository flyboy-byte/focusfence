package app.focusfence

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.focusfence.data.EventLog
import app.focusfence.data.MonitorSettings
import app.focusfence.data.ReviewStore
import app.focusfence.databinding.ActivityReviewBinding
import app.focusfence.dns.LogEvents
import app.focusfence.dns.ReviewPolicy
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * The owner's own look at screenshots that were flagged or that the body
 * check matched. Local-only (see [ReviewPolicy]); answering "not a problem" or
 * "real" deletes the image and logs a `rev` record so detection can be tuned
 * from what actually happened. Answers never change what a partner is sent; "Send blurred" is the one way a shot
 * reaches a partner, and only as a [app.focusfence.dns.ShotBlur] thumbnail.
 */
class ReviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReviewBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.reviewSwitch.setOnCheckedChangeListener { _, on ->
            MonitorSettings.setReviewEnabled(this, on)
            bind()
        }
        binding.reviewPercentButton.setOnClickListener {
            val choices = ReviewPolicy.PERCENT_CHOICES
            val labels = choices.map { "$it%" }.toTypedArray()
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.review_percent_title)
                .setSingleChoiceItems(labels, choices.indexOf(MonitorSettings.reviewPercent(this)).coerceAtLeast(0)) { d, i ->
                    MonitorSettings.setReviewPercent(this, choices[i])
                    d.dismiss()
                    bind()
                }
                .show()
        }
        binding.reviewClearButton.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.review_clear_confirm)
                .setPositiveButton(R.string.review_clear) { _, _ -> ReviewStore.clear(this); bind() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        bind()
    }

    private fun bind() {
        val on = MonitorSettings.reviewEnabled(this)
        binding.reviewSwitch.setOnCheckedChangeListener(null)
        binding.reviewSwitch.isChecked = on
        binding.reviewSwitch.setOnCheckedChangeListener { _, v -> MonitorSettings.setReviewEnabled(this, v); bind() }
        binding.reviewPercentButton.text = getString(R.string.review_percent_button, MonitorSettings.reviewPercent(this))
        binding.reviewPercentButton.visibility = if (on) View.VISIBLE else View.GONE

        val items = ReviewStore.list(this)
        binding.reviewList.removeAllViews()
        binding.reviewEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.reviewClearButton.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        val inflater = LayoutInflater.from(this)
        for ((entry, file) in items) binding.reviewList.addView(row(inflater, entry, file))
    }

    private fun row(inflater: LayoutInflater, e: ReviewPolicy.Entry, file: File): View {
        val v = inflater.inflate(R.layout.item_review, binding.reviewList, false)
        val image = v.findViewById<ImageView>(R.id.reviewImage)
        // Small file (<= 720 px edge): decoding on the UI thread is fine.
        image.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
        val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(e.t))
        // Plan 20: a card that didn't flag carries no "porn 84%" headline (it read as a flag); a flag shows what partners were told.
        val title = ReviewPolicy.title(e)
        v.findViewById<TextView>(R.id.reviewMeta).text =
            if (title == null) getString(R.string.review_meta_plain, UiUtil.appLabel(this, e.pkg), time)
            else getString(R.string.review_meta, UiUtil.appLabel(this, e.pkg), title.first, title.second, time)
        val scores = v.findViewById<TextView>(R.id.reviewScores).apply {
            text = ReviewPolicy.breakdown(e.scores)
            visibility = View.GONE
        }
        // The reason in words first; the models' numbers only if asked for.
        v.findViewById<TextView>(R.id.reviewReason).apply {
            val reason = ReviewPolicy.reason(e.scores)
            visibility = if (reason == null) View.GONE else View.VISIBLE
            when (reason) {
                ReviewPolicy.Reason.SURE_NUDITY -> setText(R.string.review_why_nudity)
                ReviewPolicy.Reason.WORDS -> setText(R.string.review_why_words)
                ReviewPolicy.Reason.SEEN_TWICE -> setText(R.string.review_why_twice)
                ReviewPolicy.Reason.PICTURE_ONLY -> setText(R.string.review_why_picture)
                null -> Unit
            }
            // Held back by the second model: say so, so "sure" above doesn't contradict "not sent" below.
            when (ReviewPolicy.second(e.scores)) {
                ReviewPolicy.Second.DISAGREED -> append("\n" + getString(R.string.review_second_disagreed))
                ReviewPolicy.Second.UNAVAILABLE -> append("\n" + getString(R.string.review_second_unavailable))
                null -> Unit
            }
        }
        v.findViewById<Button>(R.id.reviewShowScores).apply {
            visibility = if (scores.text.isEmpty()) View.GONE else View.VISIBLE
            setOnClickListener { scores.visibility = View.VISIBLE; visibility = View.GONE }
        }
        val queued = ReviewPolicy.queued(e.scores)
        v.findViewById<TextView>(R.id.reviewStatus).apply {
            when (ReviewPolicy.status(e.scores)) {
                ReviewPolicy.Status.QUEUED -> text = shareLine(ReviewPolicy.shareId(e.scores))
                ReviewPolicy.Status.SAME_SCENE -> {
                    val id = ReviewPolicy.shareId(e.scores)
                    text = getString(R.string.review_status_same_scene) +
                        if (id == null) "" else " " + shareLine(id)
                }
                ReviewPolicy.Status.UNCERTAIN -> setText(R.string.review_status_uncertain)
                ReviewPolicy.Status.FLAGGED_NOT_SENT -> setText(R.string.review_status_flag_unsent)
                ReviewPolicy.Status.NOT_FLAGGED -> setText(R.string.review_status_not_flagged)
                // Older cards: whether they flagged wasn't recorded, only whether they were queued.
                ReviewPolicy.Status.UNKNOWN ->
                    if (queued == null) visibility = View.GONE else setText(R.string.review_status_local)
            }
        }
        v.findViewById<Button>(R.id.reviewWrong).setOnClickListener { answer(e, file, "wrong") }
        v.findViewById<Button>(R.id.reviewReal).setOnClickListener { answer(e, file, "ok") }
        v.findViewById<Button>(R.id.reviewShare).apply {
            // Already on its way: sending it again would only repeat the alert.
            if (queued == true) visibility = View.GONE
            setOnClickListener { share(e, file) }
        }
        return v
    }

    /** Where a flagged card's picture is now. */
    private fun shareLine(id: String?): String {
        if (id == null) return getString(R.string.review_status_unrecorded)
        val now = System.currentTimeMillis()
        val (state, t) = app.focusfence.sync.ShareQueue.state(this, id, now)
        return when (state) {
            app.focusfence.dns.ShareState.State.NOTE_WINDOW -> getString(R.string.review_status_window, ((t - now) / 60_000 + 1).toInt())
            app.focusfence.dns.ShareState.State.WAITING -> getString(R.string.review_status_waiting)
            app.focusfence.dns.ShareState.State.FAILED -> getString(R.string.review_status_failed)
            app.focusfence.dns.ShareState.State.EXPIRED -> getString(R.string.review_status_expired)
            app.focusfence.dns.ShareState.State.SENDING -> getString(R.string.review_status_sending)
            app.focusfence.dns.ShareState.State.ON_SERVER ->
                getString(R.string.review_status_on_server, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t))) +
                    // Removed partners can't open it: say so rather than imply someone will see it.
                    if (app.focusfence.sync.SyncStore.partnerCount(this) == 0) " " + getString(R.string.review_status_no_partners) else ""
            app.focusfence.dns.ShareState.State.UNKNOWN -> getString(R.string.review_status_unrecorded)
        }
    }

    /** Phase 2 level B: the owner chooses; only the [app.focusfence.dns.ShotBlur] thumbnail goes, never the image. */
    private fun share(e: ReviewPolicy.Entry, file: File) {
        if (app.focusfence.sync.SyncStore.deviceId(this) == null) {
            android.widget.Toast.makeText(this, R.string.review_share_no_server, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return
        val thumb = app.focusfence.sync.ShareQueue.thumbnail(bmp)
        bmp.recycle()
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        box.addView(ImageView(this).apply {
            setImageBitmap(app.focusfence.sync.ShareQueue.preview(thumb, (160 * resources.displayMetrics.density).toInt()))
            adjustViewBounds = true
            contentDescription = getString(R.string.review_image_desc)
        })
        box.addView(TextView(this).apply { setText(R.string.review_share_body); setPadding(0, pad / 2, 0, 0) })
        val note = android.widget.EditText(this).apply { setHint(R.string.review_share_note); maxLines = 3; filters = arrayOf(android.text.InputFilter.LengthFilter(200)) }
        box.addView(note)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.review_share_title)
            .setView(box)
            .setPositiveButton(R.string.review_share_send) { _, _ ->
                val (label, percent) = ReviewPolicy.title(e) ?: (e.label to e.percent)
                val id = app.focusfence.sync.ShareQueue.enqueue(this, thumb, e.t, UiUtil.appLabel(this, e.pkg), label, percent, note.text?.toString().orEmpty())
                ReviewStore.markShared(file, e, id)
                bind()
                android.widget.Toast.makeText(this, R.string.review_share_sent, android.widget.Toast.LENGTH_LONG).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun answer(e: ReviewPolicy.Entry, file: File, verdict: String) {
        EventLog.activity(LogEvents.review(System.currentTimeMillis(), e.t, e.pkg, e.label, e.percent, verdict))
        ReviewStore.delete(this, file)
        bind()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
