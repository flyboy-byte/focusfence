package app.focusfence.gallery

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.focusfence.databinding.ItemAppUseBinding
import app.focusfence.databinding.ItemCardBinding
import app.focusfence.databinding.RowPrefBinding
import app.focusfence.databinding.RowPrefSwitchBinding
import app.focusfence.ui.StatusColors
import app.focusfence.ui.Tiles
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as M

/**
 * The shared components on one screen, built from the real layouts and theme roles, with invented text only. It starts
 * no service, asks for no permission and changes nothing. [GalleryActivity] shows it; the screenshot test compares it.
 */
object ComponentGallery {
    fun build(context: Context): View {
        val dp = context.resources.displayMetrics.density
        val inflater = LayoutInflater.from(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * dp).toInt()
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(MaterialColors.getColor(context, M.attr.colorSurface, 0))
        }
        fun add(v: View, top: Int = 12) = root.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (top * dp).toInt() })

        fun hero(title: String, sub: String, fill: Int, text: Int) = MaterialCardView(context).apply {
            val out = android.util.TypedValue()
            if (context.theme.resolveAttribute(app.focusfence.R.attr.ffHeroCorner, out, true)) radius = out.getDimension(resources.displayMetrics)
            setCardBackgroundColor(MaterialColors.getColor(this, fill))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val p = (20 * dp).toInt(); setPadding(p, p, p, p)
                listOf(title to M.attr.textAppearanceHeadlineSmall, sub to M.attr.textAppearanceBodyMedium).forEach { (t, look) ->
                    addView(TextView(context).apply {
                        val a = android.util.TypedValue(); context.theme.resolveAttribute(look, a, true); setTextAppearance(a.resourceId)
                        this.text = t
                        setTextColor(MaterialColors.getColor(this, text))
                    })
                }
            })
        }
        add(hero("Protected", "Websites are filtered.", M.attr.colorPrimaryContainer, M.attr.colorOnPrimaryContainer), 0)
        add(hero("Checks not working", "Screen checks aren’t running.", M.attr.colorTertiaryContainer, M.attr.colorOnTertiaryContainer))
        add(hero("Not protected", "The filter is off.", M.attr.colorErrorContainer, M.attr.colorOnErrorContainer))

        val group = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        RowPrefBinding.inflate(inflater, group, true).apply {
            prefTitle.text = "A setting with a long name that has to wrap onto a second line"
            prefSummary.text = "And a summary under it"; prefSummary.visibility = View.VISIBLE
        }
        RowPrefSwitchBinding.inflate(inflater, group, true).apply { prefTitle.text = "A switch, on"; prefSwitch.isChecked = true }
        RowPrefSwitchBinding.inflate(inflater, group, true).apply { prefTitle.text = "A switch, disabled"; prefSwitch.isEnabled = false; root.alpha = 0.5f }
        ItemCardBinding.inflate(inflater, group, true).apply { cardTitle.text = "A summary card"; cardBody.text = "Two lines of\nsample text" }
        listOf("Example Browser" to 1000, "Example Video" to 320).forEach { (name, bar) ->
            ItemAppUseBinding.inflate(inflater, group, true).apply { useName.text = name; useTime.text = "42 min"; useBar.progress = bar }
        }
        Tiles.group(group)
        add(group)

        add(MaterialButton(context).apply { text = "Primary button" })
        add(MaterialButton(context, null, M.attr.materialButtonOutlinedStyle).apply { text = "Secondary button" }, 4)
        add(TextView(context).apply { text = "Working"; setTextColor(StatusColors.good(this)) })
        add(TextView(context).apply { text = "Needs you"; setTextColor(StatusColors.warn(this)) }, 4)
        add(TextView(context).apply { text = "Broken"; setTextColor(StatusColors.bad(this)) }, 4)
        return root
    }
}
