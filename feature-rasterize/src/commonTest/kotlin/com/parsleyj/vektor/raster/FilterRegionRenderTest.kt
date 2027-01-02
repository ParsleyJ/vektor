package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Nothing of a filter's result is drawn outside its region: by default 10% more than the shape on each side, here 8 to 32. */
class FilterRegionRenderTest {
    @Test
    fun `a blur ends at the default region`() =
        runTest {
            val pixels =
                pixels(
                    content = """<filter id="f"><feGaussianBlur stdDeviation="3"/></filter><rect $BOX filter="url(#f)"/>""",
                )

            assertNotEquals(illegal = Color.Transparent, actual = pixels[INSIDE, MIDDLE])
            assertEquals(expected = Color.Transparent, actual = pixels[OUTSIDE, MIDDLE])
        }

    @Test
    fun `a filter that paints transparent pixels fills its region only`() =
        runTest {
            val opaque = """<feComponentTransfer><feFuncA type="table" tableValues="1 1"/></feComponentTransfer>"""
            val pixels = pixels(content = """<filter id="f">$opaque</filter><rect $BOX filter="url(#f)"/>""")

            assertEquals(expected = 1f, actual = pixels[INSIDE, INSIDE].alpha)
            assertEquals(expected = Color.Transparent, actual = pixels[OUTSIDE, MIDDLE])
        }

    @Test
    fun `the regions of a filter and a mask cut a wide stroke`() =
        runTest {
            val definitions = """<filter id="f"><feOffset/></filter><mask id="m"><rect width="40" height="40" fill="#fff"/></mask>"""
            for (effect in listOf("""filter="url(#f)"""", """mask="url(#m)"""")) {
                val pixels = pixels(content = """$definitions<rect $BOX stroke="red" stroke-width="12" $effect/>""")

                assertNotEquals(illegal = Color.Transparent, actual = pixels[INSIDE, MIDDLE], message = effect)
                assertEquals(expected = Color.Transparent, actual = pixels[OUTSIDE, MIDDLE], message = effect)
            }
        }

    /** @covers SVG11.15.5.04 */
    @Test
    fun `a region without a width hides the element`() =
        runTest {
            for (width in listOf("0", "-1")) {
                val pixels =
                    pixels(
                        content = """<filter id="f" width="$width"><feOffset/></filter><rect $BOX filter="url(#f)"/>""",
                    )

                assertEquals(expected = Color.Transparent, actual = pixels[MIDDLE, MIDDLE], message = width)
            }
        }

    @Test
    fun `a CSS blur has no region`() =
        runTest {
            val pixels = pixels(content = """<rect $BOX style="filter: blur(3px)"/>""")

            assertNotEquals(illegal = Color.Transparent, actual = pixels[OUTSIDE, MIDDLE])
        }

    private suspend fun pixels(content: String): PixelMap {
        awaitSkiaRuntime()
        val xml = """<svg viewBox="0 0 40 40">$content</svg>"""
        return VektorRasterizer
            .rasterize(
                document = VektorParser.parse(xml = xml).doc,
                size = PixelSize(width = SIDE, height = SIDE),
            ).bitmap
            .toRasterPixelMap()
    }

    private companion object {
        const val SIDE = 40
        const val MIDDLE = 20
        const val INSIDE = 9
        const val OUTSIDE = 6
        const val BOX = """x="10" y="10" width="20" height="20" fill="red""""
    }
}
