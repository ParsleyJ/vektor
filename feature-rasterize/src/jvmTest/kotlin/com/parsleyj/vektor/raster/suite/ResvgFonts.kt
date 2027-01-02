package com.parsleyj.vektor.raster.suite

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.parsleyj.vektor.raster.FontData
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import java.nio.file.Files
import java.nio.file.Path
import com.parsleyj.vektor.document.style.FontStyle as VektorFontStyle

private val RESVG_FONTS: Path = Path.of("test-resources/resvg-suite/fonts")

private fun resvgFont(
    file: String,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
): Font =
    Font(
        identity = "$file.ttf",
        data = Files.readAllBytes(RESVG_FONTS.resolve("$file.ttf")),
        weight = weight,
        style = style,
    )

private fun single(file: String): FontFamily = FontFamily(resvgFont(file = file))

/**
 * Fonts pinned the way resvg's own harness does (ADR-0026 Q2): the five generics map to
 * the suite's bundled faces, and the named families the fixtures use resolve to their
 * files in `resvg-suite/fonts`. NotoSans-ExtraCondensed is left out: Compose has no stretch axis.
 */
internal val resvgFamilies: Map<String, FontFamily> by lazy {
    val notoSans =
        FontFamily(
            resvgFont(file = "NotoSans-Regular"),
            resvgFont(file = "NotoSans-Thin", weight = FontWeight.Thin),
            resvgFont(file = "NotoSans-Light", weight = FontWeight.Light),
            resvgFont(file = "NotoSans-Bold", weight = FontWeight.Bold),
            resvgFont(file = "NotoSans-Black", weight = FontWeight.Black),
            resvgFont(file = "NotoSans-Italic", style = FontStyle.Italic),
        )
    mapOf(
        "sans-serif" to notoSans,
        "serif" to single(file = "NotoSerif-Regular"),
        "monospace" to single(file = "NotoMono-Regular"),
        "cursive" to single(file = "Yellowtail-Regular"),
        "fantasy" to single(file = "SedgwickAveDisplay-Regular"),
        "Noto Sans" to notoSans,
        "Noto Serif" to single(file = "NotoSerif-Regular"),
        "Noto Mono" to single(file = "NotoMono-Regular"),
        "Noto Sans Devanagari" to single(file = "NotoSansDevanagari-Regular"),
        "Noto Color Emoji" to single(file = "NotoColorEmoji"),
        "Source Sans Pro" to single(file = "SourceSansPro-Regular"),
        "Amiri" to single(file = "Amiri-Regular"),
        "Mplus 1p" to single(file = "MPLUS1p-Regular"),
        "Yellowtail" to single(file = "Yellowtail-Regular"),
        "Sedgwick Ave Display" to single(file = "SedgwickAveDisplay-Regular"),
    )
}

/** The resolver [ResvgSuiteTest] renders the suite with. */
internal val resvgFontResolver: FontLookup by lazy {
    val byName = resvgFamilies.mapKeys { (name, _) -> name.trim().lowercase() }
    FontLookup { family, _, _ -> byName[family.trim().lowercase()] }
}

private data class RasterFace(
    val file: String,
    val weight: Int,
    val style: VektorFontStyle,
)

private val NOTO_SANS_FACES: List<RasterFace> =
    listOf(
        RasterFace(file = "NotoSans-Regular", weight = 400, style = VektorFontStyle.NORMAL),
        RasterFace(file = "NotoSans-Thin", weight = 100, style = VektorFontStyle.NORMAL),
        RasterFace(file = "NotoSans-Light", weight = 300, style = VektorFontStyle.NORMAL),
        RasterFace(file = "NotoSans-Bold", weight = 700, style = VektorFontStyle.NORMAL),
        RasterFace(file = "NotoSans-Black", weight = 900, style = VektorFontStyle.NORMAL),
        RasterFace(file = "NotoSans-Italic", weight = 400, style = VektorFontStyle.ITALIC),
    )

private val RESVG_RASTER_FAMILIES: Map<String, List<RasterFace>> =
    mapOf(
        "sans-serif" to NOTO_SANS_FACES,
        "serif" to
            listOf(element = RasterFace(file = "NotoSerif-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "monospace" to
            listOf(element = RasterFace(file = "NotoMono-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "cursive" to
            listOf(element = RasterFace(file = "Yellowtail-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "fantasy" to
            listOf(
                element = RasterFace(file = "SedgwickAveDisplay-Regular", weight = 400, style = VektorFontStyle.NORMAL),
            ),
        "Noto Sans" to NOTO_SANS_FACES,
        "Noto Serif" to
            listOf(element = RasterFace(file = "NotoSerif-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "Noto Mono" to
            listOf(element = RasterFace(file = "NotoMono-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "Noto Sans Devanagari" to
            listOf(
                element = RasterFace(file = "NotoSansDevanagari-Regular", weight = 400, style = VektorFontStyle.NORMAL),
            ),
        "Noto Color Emoji" to
            listOf(element = RasterFace(file = "NotoColorEmoji", weight = 400, style = VektorFontStyle.NORMAL)),
        "Source Sans Pro" to
            listOf(element = RasterFace(file = "SourceSansPro-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "Amiri" to listOf(element = RasterFace(file = "Amiri-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "Mplus 1p" to
            listOf(element = RasterFace(file = "MPLUS1p-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "Yellowtail" to
            listOf(element = RasterFace(file = "Yellowtail-Regular", weight = 400, style = VektorFontStyle.NORMAL)),
        "Sedgwick Ave Display" to
            listOf(
                element = RasterFace(file = "SedgwickAveDisplay-Regular", weight = 400, style = VektorFontStyle.NORMAL),
            ),
    )

/** The raster resolver [ResvgSuiteTest] and headless text tests render the suite with. */
internal val resvgRasterFontResolver: RasterFontResolver by lazy {
    val loaded = mutableMapOf<String, FontData>()
    RasterFontResolver { family, weight, style ->
        val faces = RESVG_RASTER_FAMILIES[family] ?: return@RasterFontResolver null
        val face = chooseFace(faces = faces, weight = weight.weight, style = style)
        loaded.getOrPut(key = face.file) {
            FontData(identity = "${face.file}.ttf", data = Files.readAllBytes(RESVG_FONTS.resolve("${face.file}.ttf")))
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
            styled.sortedWith(
                comparator = compareByDescending<RasterFace> { it.weight <= weight }.thenByDescending { it.weight },
            )
        } else {
            styled.sortedWith(comparator = compareByDescending<RasterFace> { it.weight >= weight }.thenBy { it.weight })
        }
    return ordered.firstOrNull() ?: faces.first()
}
