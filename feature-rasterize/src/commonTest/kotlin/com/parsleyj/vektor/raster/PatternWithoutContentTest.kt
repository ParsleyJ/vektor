package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Only a pattern without child elements takes the tile of the one that its `href` names. */
class PatternWithoutContentTest {
    @Test
    fun `a pattern whose only use names nothing paints nothing`() =
        runTest {
            for (use in listOf("""<use href="#nope"/>""", """<use href="#p"/>""", """<use/>""")) {
                assertEquals(expected = 0f, actual = alphaOf(svg = patternWith(child = use)), message = use)
            }
            assertEquals(
                expected = 1f,
                actual = alphaOf(svg = patternWith(child = "<!-- nothing -->")),
                message = "without child elements",
            )
        }

    @Test
    fun `a pattern that holds only metadata paints nothing after writing either`() =
        runTest {
            val svg = patternWith(child = "<metadata>x</metadata>")
            assertEquals(expected = 0f, actual = alphaOf(svg = svg))
            assertEquals(expected = 0f, actual = alphaOf(svg = writeSvg(doc = VektorParser.parse(xml = svg).doc).svg))
        }

    private fun patternWith(child: String): String =
        """
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10">
          <pattern id="t" width="10" height="10" patternUnits="userSpaceOnUse"><rect width="10" height="10" fill="red"/></pattern>
          <pattern id="p" href="#t">$child</pattern>
          <rect width="10" height="10" fill="url(#p)"/>
        </svg>
        """.trimIndent()

    private suspend fun alphaOf(svg: String): Float {
        awaitSkiaRuntime()
        return VektorRasterizer
            .rasterize(document = VektorParser.parse(xml = svg).doc, size = PixelSize(width = 10, height = 10))
            .bitmap
            .toRasterPixelMap()[5, 5]
            .alpha
    }
}
