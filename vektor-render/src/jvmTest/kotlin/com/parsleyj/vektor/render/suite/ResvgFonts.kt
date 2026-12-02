package com.parsleyj.vektor.render.suite

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.fontResolverOf
import java.nio.file.Files
import java.nio.file.Path

private val RESVG_FONTS: Path = Path.of("test-resources/resvg-suite/fonts")

private fun resvgFont(
    file: String,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
): Font = Font(identity = "$file.ttf", data = Files.readAllBytes(RESVG_FONTS.resolve("$file.ttf")), weight = weight, style = style)

private fun single(file: String): FontFamily = FontFamily(resvgFont(file))

/**
 * Fonts pinned the way resvg's own harness does (ADR-0026 Q2): the five generics map to
 * the suite's bundled faces, and the named families the fixtures use resolve to their
 * files in `resvg-suite/fonts`. NotoSans-ExtraCondensed is left out: Compose has no stretch axis.
 */
internal val resvgFamilies: Map<String, FontFamily> by lazy {
    val notoSans =
        FontFamily(
            resvgFont("NotoSans-Regular"),
            resvgFont("NotoSans-Thin", FontWeight.Thin),
            resvgFont("NotoSans-Light", FontWeight.Light),
            resvgFont("NotoSans-Bold", FontWeight.Bold),
            resvgFont("NotoSans-Black", FontWeight.Black),
            resvgFont("NotoSans-Italic", style = FontStyle.Italic),
        )
    mapOf(
        "sans-serif" to notoSans,
        "serif" to single("NotoSerif-Regular"),
        "monospace" to single("NotoMono-Regular"),
        "cursive" to single("Yellowtail-Regular"),
        "fantasy" to single("SedgwickAveDisplay-Regular"),
        "Noto Sans" to notoSans,
        "Noto Serif" to single("NotoSerif-Regular"),
        "Noto Mono" to single("NotoMono-Regular"),
        "Noto Sans Devanagari" to single("NotoSansDevanagari-Regular"),
        "Noto Color Emoji" to single("NotoColorEmoji"),
        "Source Sans Pro" to single("SourceSansPro-Regular"),
        "Amiri" to single("Amiri-Regular"),
        "Mplus 1p" to single("MPLUS1p-Regular"),
        "Yellowtail" to single("Yellowtail-Regular"),
        "Sedgwick Ave Display" to single("SedgwickAveDisplay-Regular"),
    )
}

/** The resolver [ResvgSuiteTest] renders the suite with. */
internal val resvgFontResolver: FontResolver by lazy { fontResolverOf(resvgFamilies) }
