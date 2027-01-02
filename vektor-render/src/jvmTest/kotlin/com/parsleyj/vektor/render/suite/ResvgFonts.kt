package com.parsleyj.vektor.render.suite

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.parsleyj.vektor.FontData
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.RasterFontResolver
import com.parsleyj.vektor.core.style.FontStyle as VektorFontStyle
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

private data class RasterFace(
    val file: String,
    val weight: Int,
    val style: VektorFontStyle,
)

private val NOTO_SANS_FACES: List<RasterFace> =
    listOf(
        RasterFace("NotoSans-Regular", 400, VektorFontStyle.NORMAL),
        RasterFace("NotoSans-Thin", 100, VektorFontStyle.NORMAL),
        RasterFace("NotoSans-Light", 300, VektorFontStyle.NORMAL),
        RasterFace("NotoSans-Bold", 700, VektorFontStyle.NORMAL),
        RasterFace("NotoSans-Black", 900, VektorFontStyle.NORMAL),
        RasterFace("NotoSans-Italic", 400, VektorFontStyle.ITALIC),
    )

private val RESVG_RASTER_FAMILIES: Map<String, List<RasterFace>> =
    mapOf(
        "sans-serif" to NOTO_SANS_FACES,
        "serif" to listOf(RasterFace("NotoSerif-Regular", 400, VektorFontStyle.NORMAL)),
        "monospace" to listOf(RasterFace("NotoMono-Regular", 400, VektorFontStyle.NORMAL)),
        "cursive" to listOf(RasterFace("Yellowtail-Regular", 400, VektorFontStyle.NORMAL)),
        "fantasy" to listOf(RasterFace("SedgwickAveDisplay-Regular", 400, VektorFontStyle.NORMAL)),
        "Noto Sans" to NOTO_SANS_FACES,
        "Noto Serif" to listOf(RasterFace("NotoSerif-Regular", 400, VektorFontStyle.NORMAL)),
        "Noto Mono" to listOf(RasterFace("NotoMono-Regular", 400, VektorFontStyle.NORMAL)),
        "Noto Sans Devanagari" to listOf(RasterFace("NotoSansDevanagari-Regular", 400, VektorFontStyle.NORMAL)),
        "Noto Color Emoji" to listOf(RasterFace("NotoColorEmoji", 400, VektorFontStyle.NORMAL)),
        "Source Sans Pro" to listOf(RasterFace("SourceSansPro-Regular", 400, VektorFontStyle.NORMAL)),
        "Amiri" to listOf(RasterFace("Amiri-Regular", 400, VektorFontStyle.NORMAL)),
        "Mplus 1p" to listOf(RasterFace("MPLUS1p-Regular", 400, VektorFontStyle.NORMAL)),
        "Yellowtail" to listOf(RasterFace("Yellowtail-Regular", 400, VektorFontStyle.NORMAL)),
        "Sedgwick Ave Display" to listOf(RasterFace("SedgwickAveDisplay-Regular", 400, VektorFontStyle.NORMAL)),
    )

/** The raster resolver [ResvgSuiteTest] and headless text tests render the suite with. */
internal val resvgRasterFontResolver: RasterFontResolver by lazy {
    val loaded = mutableMapOf<String, FontData>()
    RasterFontResolver { family, weight, style ->
        val faces = RESVG_RASTER_FAMILIES[family] ?: return@RasterFontResolver null
        val face = chooseFace(faces, weight.weight, style)
        loaded.getOrPut(face.file) {
            FontData("${face.file}.ttf", Files.readAllBytes(RESVG_FONTS.resolve("${face.file}.ttf")))
        }
    }
}

private fun chooseFace(
    faces: List<RasterFace>,
    weight: Int,
    style: VektorFontStyle,
): RasterFace {
    val styled = faces.filter { it.style == style }.ifEmpty { faces }
    val ordered =
        if (weight <= 500) {
            styled.sortedWith(compareByDescending<RasterFace> { it.weight <= weight }.thenByDescending { it.weight })
        } else {
            styled.sortedWith(compareByDescending<RasterFace> { it.weight >= weight }.thenBy { it.weight })
        }
    return ordered.firstOrNull() ?: faces.first()
}
