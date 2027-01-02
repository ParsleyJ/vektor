package com.parsleyj.vektor.raster.suite

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.parsleyj.vektor.raster.FontData
import com.parsleyj.vektor.raster.RasterFontResolver
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.document.style.FontStyle as VektorFontStyle

/** Pins the resvg harness fonts (ADR-0026 Q2). */
internal class ResvgFontsTest {
    @Test
    fun `each generic family maps to the resvg pinned font`() {
        assertEquals(expected = resolve(family = "Noto Sans"), actual = resolve(family = "sans-serif"))
        val notoSans =
            FontFamily(
                face(file = "NotoSans-Regular"),
                face(file = "NotoSans-Thin", weight = FontWeight.Thin),
                face(file = "NotoSans-Light", weight = FontWeight.Light),
                face(file = "NotoSans-Bold", weight = FontWeight.Bold),
                face(file = "NotoSans-Black", weight = FontWeight.Black),
                face(file = "NotoSans-Italic", style = FontStyle.Italic),
            )
        assertEquals(expected = notoSans, actual = resolve(family = "sans-serif"))
        assertEquals(expected = familyOf(file = "NotoSerif-Regular"), actual = resolve(family = "serif"))
        assertEquals(expected = familyOf(file = "NotoMono-Regular"), actual = resolve(family = "monospace"))
        assertEquals(expected = familyOf(file = "Yellowtail-Regular"), actual = resolve(family = "cursive"))
        assertEquals(expected = familyOf(file = "SedgwickAveDisplay-Regular"), actual = resolve(family = "fantasy"))
        assertNotEquals(
            illegal = familyOf(file = "NotoMono-Regular"),
            actual = resolve(family = "serif"),
            message = "identity must discriminate font files",
        )
    }

    @Test
    fun `resvg suite renders through the harness resolver`() {
        val counting = CountingResolver(delegate = resvgRasterFontResolver)
        val fixture = "cursive.svg"
        val result =
            runSuite(
                suiteRoot = Path.of("test-resources/resvg-suite/tests/text/font-family"),
                manifest = Manifest(entries = mapOf(pair = fixture to EntryPolicy.Pass(score = 0f))),
                fontResolver = counting,
            )
        assertEquals(expected = 1, actual = result.asserted)
        assertTrue(
            actual = "cursive" in counting.asked,
            message = "the suite never asked the resolver for cursive; asked: ${counting.asked}",
        )
    }
}

private class CountingResolver(
    private val delegate: RasterFontResolver,
) : RasterFontResolver {
    val asked = mutableListOf<String>()

    override fun resolve(
        family: String,
        weight: com.parsleyj.vektor.raster.FontWeight,
        style: VektorFontStyle,
    ): FontData? {
        asked += family
        return delegate.resolve(family = family, weight = weight, style = style)
    }
}

private fun resolve(family: String): FontFamily? =
    resvgFontResolver.resolve(family = family, weight = FontWeight.Normal, style = FontStyle.Normal)

// Skiko fonts compare by identity, weight and style, so empty data is enough to name the file.
private fun face(
    file: String,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
) = Font(identity = "$file.ttf", data = ByteArray(size = 0), weight = weight, style = style)

private fun familyOf(file: String): FontFamily = FontFamily(face(file = file))
