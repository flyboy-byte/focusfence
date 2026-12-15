package app.focusfence.gallery

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import app.focusfence.dns.Digest
import app.focusfence.dns.Goals
import app.focusfence.dns.PartnerView
import app.focusfence.ui.PartnerBoard
import com.google.android.material.R as M
import com.google.android.material.color.MaterialColors
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The partner screen's states side by side, with invented people and alerts, at a fixed moment. */
object PartnerGallery {
    private fun at(day: Int, hour: Int, min: Int) = LocalDateTime.of(2026, 12, day, hour, min).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = at(15, 9, 40)
    private const val WORDS = "Explicit words on screen in "

    private fun person(name: String, vararg alerts: Pair<Long, String>, online: Boolean = true, seen: Long = now - 6 * 60_000, fetched: Long = now - 60_000, ready: Boolean = true) =
        PartnerView.person(PartnerView.Input(name, alerts.toList(), ready, false, 0, fetched, online, seen), now, ZoneOffset.UTC)

    private val busy = person("Jordan", at(13, 18, 10) to Digest.FILTER_STOPPED, at(13, 18, 50) to Digest.FILTER_RUNNING,
        at(14, 23, 48) to "Tried to open blocked Adult sites 3 times in 10 minutes", at(14, 23, 52) to WORDS + "Example App", at(15, 9, 21) to WORDS + "Example Browser")
    private val earlier = person("Alex", at(11, 20, 5) to WORDS + "Example App")
    private val clear = person("Sam")
    private val off = person("Robin", at(15, 7, 10) to Digest.FILTER_STOPPED)
    private val silent = person("Casey", online = false, seen = at(14, 22, 40))
    private val goals = listOf(Goals.Shared("Off my phone by 11", 5, 4, 4, "g1"))

    fun build(context: Context): View {
        val dp = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply { setBackgroundColor(MaterialColors.getColor(context, M.attr.colorSurface, 0)) }
        fun screen(draw: PartnerBoard.(LinearLayout) -> Unit) {
            val c = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; val p = (16 * dp).toInt(); setPadding(p, p, p, p) }
            PartnerBoard(context, now, ZoneOffset.UTC).draw(c)
            row.addView(c, LinearLayout.LayoutParams((360 * dp).toInt(), WRAP_CONTENT))
        }
        val none = PartnerBoard.Actions()
        screen { everyone(it, listOf(busy, earlier, clear), none) }
        screen { one(it, busy, emptyList(), true, none) }
        screen { one(it, clear, goals, true, none) }
        screen { one(it, off, emptyList(), false, none) }
        screen { one(it, silent, emptyList(), null, none) }
        screen { everyone(it, listOf(clear, earlier, person("Lee", ready = false)), none); one(it, person("Kim", fetched = now - 9 * 3_600_000L), emptyList(), null, none) }
        row.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
        return row
    }
}
