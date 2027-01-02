package com.parsleyj.vektor.render.suite

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.parsleyj.vektor.FontData
import com.parsleyj.vektor.RasterFontResolver
import com.parsleyj.vektor.core.style.FontStyle as VektorFontStyle
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Pins the resvg harness fonts (ADR-0026 Q2). */
internal class ResvgFontsTest {
    @Test
    fun `each generic family maps to the resvg pinned font`() {
        assertEquals(resolve("Noto Sans"), resolve("sans-serif"))
        val notoSans =
            FontFamily(
                face("NotoSans-Regular"),
                face("NotoSans-Thin", FontWeight.Thin),
                face("NotoSans-Light", FontWeight.Light),
                face("NotoSans-Bold", FontWeight.Bold),
                face("NotoSans-Black", FontWeight.Black),
                face("NotoSans-Italic", style = FontStyle.Italic),
            )
        assertEquals(notoSans, resolve("sans-serif"))
        assertEquals(familyOf("NotoSerif-Regular"), resolve("serif"))
        assertEquals(familyOf("NotoMono-Regular"), resolve("monospace"))
        assertEquals(familyOf("Yellowtail-Regular"), resolve("cursive"))
        assertEquals(familyOf("SedgwickAveDisplay-Regular"), resolve("fantasy"))
        assertNotEquals(familyOf("NotoMono-Regular"), resolve("serif"), "identity must discriminate font files")
    }

    @Test
    fun `resvg suite renders through the harness resolver`() {
        val counting = CountingResolver(resvgRasterFontResolver)
        val fixture = "cursive.svg"
        val result =
            runSuite(
                Path.of("test-resources/resvg-suite/tests/text/font-family"),
                Manifest(mapOf(fixture to EntryPolicy.Pass(score = 0f))),
                fontResolver = counting,
            )
        assertEquals(1, result.asserted)
        assertTrue("cursive" in counting.asked, "the suite never asked the resolver for cursive; asked: ${counting.asked}")
    }
}

private class CountingResolver(
    private val delegate: RasterFontResolver,
) : RasterFontResolver {
    val asked = mutableListOf<String>()

    override fun resolve(
        family: String,
        weight: com.parsleyj.vektor.FontWeight,
        style: VektorFontStyle,
    ): FontData? {
        asked += family
        return delegate.resolve(family, weight, style)
    }
}

private fun resolve(family: String): FontFamily? = resvgFontResolver.resolve(family, FontWeight.Normal, FontStyle.Normal)

// Skiko fonts compare by identity, weight and style, so empty data is enough to name the file.
private fun face(
    file: String,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
) = Font(identity = "$file.ttf", data = ByteArray(0), weight = weight, style = style)

private fun familyOf(file: String): FontFamily = FontFamily(face(file))
