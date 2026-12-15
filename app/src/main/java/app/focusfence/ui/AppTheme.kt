package app.focusfence.ui

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import app.focusfence.R

/**
 * The app's looks (plan 25 item 6). [WALLPAPER] is the Material You colours from the phone's wallpaper (the app's own
 * green below Android 12); the others are fixed palettes in `colors_fixed.xml` / `themes_fixed.xml`.
 *
 * Adding a theme later = a palette block in `colors_fixed.xml`, a style in `themes_fixed.xml` (copy one), and one entry
 * here with its four preview colours; `ThemePaletteTest` then checks the palette's contrast. State colours must keep
 * their meaning in every theme (D-032): primary is good, tertiary needs you, error is broken.
 */
enum class AppTheme(
    val key: String,
    @StringRes val label: Int,
    /** The theme's own style, or null to keep the base theme (wallpaper colours). */
    @StyleRes val style: Int?,
    /** Preview swatch colours (colour resources): surface, primary, tertiary, error. Null for the wallpaper theme. */
    val swatch: IntArray?,
) {
    WALLPAPER("wallpaper", R.string.theme_wallpaper, null, null),
    NORD("nord", R.string.theme_nord, R.style.Theme_FocusFence_Nord,
        intArrayOf(R.color.nord_surface, R.color.nord_primary, R.color.nord_tertiary, R.color.nord_error)),
    AMOLED("amoled", R.string.theme_amoled, R.style.Theme_FocusFence_Amoled,
        intArrayOf(R.color.amoled_surface, R.color.amoled_primary, R.color.amoled_tertiary, R.color.amoled_error)),
    PAPER("paper", R.string.theme_paper, R.style.Theme_FocusFence_Paper,
        intArrayOf(R.color.paper_surface, R.color.paper_primary, R.color.paper_tertiary, R.color.paper_error));

    companion object {
        /**
         * The fixed themes are applied before an activity is created (`onActivityPreCreated`, Android 10+); on 8 and 9
         * there is no such hook, so the picker only offers the wallpaper theme there.
         */
        fun available(): List<AppTheme> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) values().toList() else listOf(WALLPAPER)

        /** A saved theme that no longer exists (Terminal, 8-bit and 80s neon went after 4.4.0) is the wallpaper one. */
        fun fromKey(key: String?): AppTheme = values().firstOrNull { it.key == key } ?: WALLPAPER
    }
}

/** The chosen theme, in its own prefs file: it is only looks, so no service listens for it. */
object ThemeStore {
    private const val PREFS = "focusfence_theme"
    private const val KEY = "theme"

    /** Raised on every change; each open screen remembers the version it was built with and recreates itself if behind. */
    @Volatile
    var version = 0
        private set

    fun current(context: Context): AppTheme {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return AppTheme.WALLPAPER
        return AppTheme.fromKey(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
    }

    fun set(context: Context, theme: AppTheme) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.key).apply()
        version++
    }
}
