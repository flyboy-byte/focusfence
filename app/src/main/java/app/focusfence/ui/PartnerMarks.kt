package app.focusfence.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import app.focusfence.dns.PartnerView
import com.google.android.material.R as M
import com.google.android.material.color.MaterialColors

/** The partner screen's marks. Each state has its own shape (check, !, ×, dash), so colour is never the only sign. */
enum class Mark { OK, LOOK, OFF, NONE;
    companion object {
        fun of(d: PartnerView.Day) = when (d) {
            PartnerView.Day.CLEAR -> OK
            PartnerView.Day.LOOK -> LOOK
            PartnerView.Day.OFF -> OFF
            PartnerView.Day.NONE -> NONE
        }
        fun of(s: PartnerView.State) = when (s) {
            PartnerView.State.CLEAR -> OK
            PartnerView.State.LOOK -> LOOK
            PartnerView.State.OFF -> OFF
            else -> NONE
        }
    }
    fun fill(v: View) = when (this) {
        OK -> StatusColors.good(v)
        LOOK -> StatusColors.warn(v)
        OFF -> StatusColors.bad(v)
        NONE -> MaterialColors.getColor(v, M.attr.colorOutline)
    }
    fun ink(v: View) = MaterialColors.getColor(v, when (this) {
        OK -> M.attr.colorOnPrimary
        LOOK -> M.attr.colorOnTertiary
        OFF -> M.attr.colorOnError
        NONE -> M.attr.colorSurface
    })
}

private fun Canvas.mark(m: Mark, cx: Float, cy: Float, r: Float, p: Paint) {
    p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = r * 0.24f
    val a = r * 0.36f
    when (m) {
        Mark.OK -> { drawLine(cx - a * 1.1f, cy + a * 0.1f, cx - a * 0.25f, cy + a * 0.9f, p); drawLine(cx - a * 0.25f, cy + a * 0.9f, cx + a * 1.15f, cy - a * 0.75f, p) }
        Mark.LOOK -> { drawLine(cx, cy - r * 0.45f, cx, cy + r * 0.08f, p); drawPoint(cx, cy + r * 0.45f, p) }
        Mark.OFF -> { drawLine(cx - a, cy - a, cx + a, cy + a, p); drawLine(cx - a, cy + a, cx + a, cy - a, p) }
        Mark.NONE -> drawLine(cx - a, cy, cx + a, cy, p)
    }
}

/** One day (or one event): a filled circle with its mark; a day nobody can know about is a dashed ring. */
class MarkView(context: Context, private val mark: Mark, private val size: Int) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(size, size)
    override fun onDraw(c: Canvas) {
        val r = size / 2f
        if (mark == Mark.NONE) {
            p.color = MaterialColors.getColor(this, M.attr.colorOnSurfaceVariant)
            p.style = Paint.Style.STROKE; p.strokeWidth = size * 0.07f
            p.pathEffect = DashPathEffect(floatArrayOf(size * 0.16f, size * 0.11f), 0f)
            c.drawCircle(r, r, r - p.strokeWidth, p)
            p.pathEffect = null
            return
        }
        p.style = Paint.Style.FILL; p.color = mark.fill(this)
        c.drawCircle(r, r, r, p)
        p.color = mark.ink(this)
        c.mark(mark, r, r, r, p)
    }
}

/** Someone's initial in a ring of their state's colour, with the state's mark at its corner. */
class AvatarView(context: Context, name: String, private val mark: Mark, private val size: Int) : View(context) {
    private val letter = name.trim().let { if (it.isEmpty()) "?" else it.substring(0, it.offsetByCodePoints(0, 1)).uppercase() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(size, size)
    override fun onDraw(c: Canvas) {
        val r = size / 2f; val ring = size * 0.05f
        p.style = Paint.Style.FILL; p.color = MaterialColors.getColor(this, M.attr.colorSurfaceContainerHighest)
        c.drawCircle(r, r, r - ring, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = ring; p.color = mark.fill(this)
        c.drawCircle(r, r, r - ring, p)
        p.style = Paint.Style.FILL; p.color = MaterialColors.getColor(this, M.attr.colorOnSurface)
        p.textSize = size * 0.4f; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD
        c.drawText(letter, r, r - (p.ascent() + p.descent()) / 2, p)
        val b = size * 0.18f; val at = size - b
        p.color = mark.fill(this)
        c.drawCircle(at, at, b, p)
        p.color = mark.ink(this)
        c.mark(mark, at, at, b, p)
    }
}
