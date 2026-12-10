package app.focusfence.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 25 item 6: every retro palette's text must be readable on its backgrounds (WCAG 4.5:1, 3:1 for outlines), and the
 * state colours must stay apart: good (primary), needs-you (tertiary) and broken (error) can't be the same colour in any
 * theme (D-032). Reads the palette straight from `colors_retro.xml`, so a new theme is covered once it has a block there.
 */
class ThemePaletteTest {
    private val xml = File("src/main/res/values/colors_retro.xml").readText()
    private val colors = Regex("""<color name="(\w+)">(#[0-9A-Fa-f]{6})</color>""").findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }
    private val themes = colors.keys.map { it.substringBefore('_') }.distinct()

    private fun lum(hex: String): Double {
        val v = hex.removePrefix("#").chunked(2).map { it.toInt(16) / 255.0 }
            .map { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2]
    }

    private fun ratio(a: String, b: String): Double {
        val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test fun everyThemeHasAPalette() {
        assertTrue(themes.toString(), themes.containsAll(listOf("terminal", "bit", "neon", "nord", "amoled", "paper")))
    }

    @Test fun textIsReadableOnItsBackground() {
        val text = listOf(
            "onSurface" to "surface", "onSurface" to "surfaceHighest", "onSurfaceVariant" to "surface",
            "onSurfaceVariant" to "surfaceContainer", "onPrimary" to "primary", "onPrimaryContainer" to "primaryContainer",
            "onSecondaryContainer" to "secondaryContainer", "onTertiary" to "tertiary", "onTertiaryContainer" to "tertiaryContainer",
            "onError" to "error", "onErrorContainer" to "errorContainer", "inverseOnSurface" to "inverseSurface",
            // State colours are drawn as text and icons on the plain surface and on cards.
            "primary" to "surface", "primary" to "surfaceContainer", "tertiary" to "surface", "error" to "surface", "error" to "surfaceContainer",
        )
        for (t in themes) for ((fg, bg) in text) {
            val r = ratio(colors.getValue("${t}_$fg"), colors.getValue("${t}_$bg"))
            assertTrue("$t: $fg on $bg is ${"%.2f".format(r)}:1", r >= 4.5)
        }
        for (t in themes) {
            val r = ratio(colors.getValue("${t}_outline"), colors.getValue("${t}_surface"))
            assertTrue("$t: outline on surface is ${"%.2f".format(r)}:1", r >= 3.0)
        }
    }

    @Test fun stateColoursAreDistinct() {
        for (t in themes) {
            val s = listOf("primary", "tertiary", "error").map { colors.getValue("${t}_$it") }
            assertTrue("$t: good, needs-you and broken must differ: $s", s.toSet().size == 3)
            // Not just different: far enough apart that a glance tells them apart.
            for (i in s.indices) for (j in i + 1 until s.size) {
                assertTrue("$t: ${s[i]} and ${s[j]} are too close", distance(s[i], s[j]) > 120)
            }
        }
    }

    /** Every theme must set every shape token, or a screen inflated under it crashes. */
    @Test fun everyThemeSetsEveryShapeToken() {
        val styles = File("src/main/res").walk().filter { it.name.startsWith("themes") && it.extension == "xml" }.joinToString("") { it.readText() }
        val blocks = Regex("""<style name="Theme\.FocusFence[\w.]*"[^>]*>(.*?)</style>""", RegexOption.DOT_MATCHES_ALL).findAll(styles).toList()
        assertTrue("${blocks.size}", blocks.size >= 7)
        for (b in blocks) for (token in listOf("ffTileOuter", "ffTileInner", "ffTileGap", "ffHeroCorner")) {
            assertTrue("${b.value.substringBefore('>')}> lacks shape token $token", token in b.groupValues[1])
        }
    }

    private fun distance(a: String, b: String): Double {
        val x = a.removePrefix("#").chunked(2).map { it.toInt(16) }
        val y = b.removePrefix("#").chunked(2).map { it.toInt(16) }
        return Math.sqrt(x.zip(y).sumOf { (p, q) -> ((p - q) * (p - q)).toDouble() })
    }
}
