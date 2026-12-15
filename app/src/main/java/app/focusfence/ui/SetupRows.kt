package app.focusfence.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.focusfence.R
import app.focusfence.dns.SetupStatus
import app.focusfence.dns.SetupStatus.Piece
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors

/**
 * The on/off list of [SetupStatus] pieces, drawn the same on first run's last screen and in the Guide (plan 25 item 5).
 * Each row: its name and an On/Off chip, one short line about it, and, when it is off, one button that goes to where it
 * is fixed. Colour is only for state ([StatusColors]); the chip's words say it too.
 */
object SetupRows {
    private class Text(val title: Int, val line: Int, val button: Int)

    private fun text(p: Piece) = when (p) {
        Piece.FILTER -> Text(R.string.setup_filter, R.string.setup_row_filter, R.string.setup_row_filter_btn)
        Piece.SCREEN_CHECKS -> Text(R.string.setup_row_checks_title, R.string.setup_row_checks, R.string.setup_row_checks_btn)
        Piece.STRICT -> Text(R.string.setup_strict, R.string.setup_row_strict, R.string.setup_row_strict_btn)
        Piece.UNINSTALL -> Text(R.string.setup_admin, R.string.setup_row_admin, R.string.setup_row_admin_btn)
        Piece.PARTNER -> Text(R.string.setup_partners, R.string.setup_row_partner, R.string.setup_row_partner_btn)
        Piece.ADS -> Text(R.string.setup_row_ads_title, R.string.setup_row_ads, R.string.setup_row_ads_btn)
        Piece.LOCKDOWN -> Text(R.string.setup_row_lockdown_title, R.string.setup_row_lockdown, R.string.setup_row_lockdown_btn)
    }

    /** Reads the phone: the same list wherever it is shown. */
    fun current(context: Context): List<SetupStatus.Row> {
        val shots = app.focusfence.data.MonitorSettings.screenshotsEnabled(context) && app.focusfence.data.MonitorSettings.aiEnabled(context)
        val partners = app.focusfence.sync.SyncStore.serverUrl(context).startsWith("https://") &&
            app.focusfence.sync.SyncStore.deviceId(context) != null &&
            app.focusfence.sync.SyncStore.partnerCount(context) != 0 // on a server with nobody following is not "on"; -1 is not known yet
        return SetupStatus.rows(
            filterRunning = app.focusfence.vpn.DnsVpnService.isRunning,
            // Wanted isn't working: without the accessibility permission nothing is checked.
            screenChecks = (shots || app.focusfence.data.MonitorSettings.textEnabled(context)) &&
                app.focusfence.UiUtil.isUrlFilterEnabled(context),
            checksWanted = shots || app.focusfence.data.MonitorSettings.textEnabled(context),
            strict = app.focusfence.data.StrictStore.isEnabled(context),
            uninstallProtection = app.focusfence.admin.DeviceAdmin.isDeviceOwner(context) || app.focusfence.admin.DeviceAdmin.isAdminActive(context),
            partner = partners,
            ads = app.focusfence.data.CategoryStore.adsBlocked(context),
            lockdown = app.focusfence.vpn.DnsVpnService.alwaysOnState,
        )
    }

    /** Where each piece is fixed (the Guide's buttons). First run handles FILTER and SCREEN_CHECKS itself. */
    fun openScreen(context: Context, piece: Piece) {
        fun go(i: android.content.Intent) = runCatching { context.startActivity(i) }
        when (piece) {
            Piece.FILTER -> go(app.focusfence.MainActivity.tabIntent(context, R.id.nav_home))
            Piece.SCREEN_CHECKS -> go(android.content.Intent(context, app.focusfence.MonitoringActivity::class.java))
            Piece.STRICT -> go(android.content.Intent(context, app.focusfence.StrictModeActivity::class.java))
            Piece.UNINSTALL -> go(android.content.Intent(context, app.focusfence.UninstallProtectionActivity::class.java))
            Piece.PARTNER -> go(android.content.Intent(context, app.focusfence.AccountabilityActivity::class.java))
            Piece.ADS -> go(android.content.Intent(context, app.focusfence.CategoriesActivity::class.java))
            Piece.LOCKDOWN -> go(android.content.Intent(android.provider.Settings.ACTION_VPN_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** "Protected", and one line about it: first run's last screen and the Guide both open with these. */
    fun headline(rows: List<SetupStatus.Row>): Pair<Int, Int> = when (SetupStatus.headline(rows, Health.filterProblem())) {
        SetupStatus.Headline.PROTECTED -> R.string.hero_on to R.string.setup_protected
        SetupStatus.Headline.FIX -> R.string.hero_problem to R.string.setup_fix
        SetupStatus.Headline.OFF -> R.string.hero_off to R.string.setup_not_on
    }

    /** The filter and anything to fix, "Check it works", then the optional extras under their own heading. */
    fun bindAll(activity: android.app.Activity, into: LinearLayout, rows: List<SetupStatus.Row>, open: (Piece) -> Unit) {
        bind(into, SetupStatus.main(rows), open)
        if (app.focusfence.vpn.DnsVpnService.isRunning) into.addView(MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonTonalStyle).apply {
            setText(R.string.check_action)
            FilterCheckUi.attach(activity, this)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = (12 * activity.resources.displayMetrics.density).toInt() })
        into.addView(TextView(activity).apply {
            setText(R.string.setup_extras)
            androidx.core.widget.TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
            setTextColor(MaterialColors.getColor(into, androidx.appcompat.R.attr.colorPrimary))
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            setPadding(0, (24 * activity.resources.displayMetrics.density).toInt(), 0, 0)
        })
        bind(into, SetupStatus.extras(rows), open)
    }

    /** Fills [into] with one row per piece; [open] is called with the piece whose button was tapped. */
    fun bind(into: LinearLayout, rows: List<SetupStatus.Row>, open: (Piece) -> Unit) {
        val ctx = into.context
        val dp = ctx.resources.displayMetrics.density
        fun px(n: Int) = (n * dp).toInt()
        for (r in rows) {
            val t = text(r.piece)
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, px(12), 0, px(12))
            }
            val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(TextView(ctx).apply {
                text = ctx.getString(t.title)
                androidx.core.widget.TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            top.addView(chip(ctx, into, r))
            card.addView(top)
            card.addView(TextView(ctx).apply {
                text = ctx.getString(t.line)
                androidx.core.widget.TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                setTextColor(MaterialColors.getColor(into, com.google.android.material.R.attr.colorOnSurfaceVariant))
                setPadding(0, px(4), 0, 0)
            })
            if (!r.on) card.addView(MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = ctx.getString(t.button)
                setOnClickListener { open(r.piece) }
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = px(8) }
            })
            card.contentDescription = ctx.getString(t.title) + ", " + ctx.getString(stateWords(r))
            into.addView(card)
            into.addView(View(ctx).apply {
                setBackgroundColor(MaterialColors.getColor(into, com.google.android.material.R.attr.colorOutlineVariant))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            })
        }
    }

    /** What the chip says: On/Off, except "Block connections without VPN", where off is the good state. */
    private fun stateWords(r: SetupStatus.Row): Int = when {
        r.piece == Piece.LOCKDOWN -> if (r.on) R.string.setup_row_lockdown_ok else R.string.setup_row_lockdown_bad
        r.on -> R.string.setup_on
        r.problem && r.piece == Piece.SCREEN_CHECKS -> R.string.setup_needs_permission
        else -> R.string.setup_off
    }

    private fun chip(ctx: Context, view: View, r: SetupStatus.Row) = Chip(ctx).apply {
        text = ctx.getString(stateWords(r))
        isClickable = false
        isCheckable = false
        isFocusable = false
        if (r.on) {
            chipBackgroundColor = ColorStateList.valueOf(StatusColors.goodContainer(view))
            setTextColor(StatusColors.onGoodContainer(view))
            chipStrokeWidth = 0f
        } else {
            chipBackgroundColor = ColorStateList.valueOf(Color.TRANSPARENT)
            // Off is neutral; only something broken gets the warning colour.
            val ink = if (r.problem) StatusColors.bad(view) else MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant)
            setTextColor(ink)
            chipStrokeColor = ColorStateList.valueOf(ink)
            chipStrokeWidth = ctx.resources.displayMetrics.density
        }
    }
}
