package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Nothing of a filter's result is drawn outside its region: by default 10% more than the shape on each side, here 8 to 32. */
class FilterRegionRenderTest {
    @Test
    fun `a blur ends at the default region`() =
        runTest {
            val pixels = pixels("""<filter id="f"><feGaussianBlur stdDeviation="3"/></filter><rect $BOX filter="url(#f)"/>""")

            assertNotEquals(Color.Transparent, pixels[INSIDE, MIDDLE])
            assertEquals(Color.Transparent, pixels[OUTSIDE, MIDDLE])
        }

    @Test
    fun `a filter that paints transparent pixels fills its region only`() =
        runTest {
            val opaque = """<feComponentTransfer><feFuncA type="table" tableValues="1 1"/></feComponentTransfer>"""
            val pixels = pixels("""<filter id="f">$opaque</filter><rect $BOX filter="url(#f)"/>""")

            assertEquals(1f, pixels[INSIDE, INSIDE].alpha)
            assertEquals(Color.Transparent, pixels[OUTSIDE, MIDDLE])
        }

    @Test
    fun `the regions of a filter and a mask cut a wide stroke`() =
        runTest {
            val definitions = """<filter id="f"><feOffset/></filter><mask id="m"><rect width="40" height="40" fill="#fff"/></mask>"""
            for (effect in listOf("""filter="url(#f)"""", """mask="url(#m)"""")) {
                val pixels = pixels("""$definitions<rect $BOX stroke="red" stroke-width="12" $effect/>""")

                assertNotEquals(Color.Transparent, pixels[INSIDE, MIDDLE], effect)
                assertEquals(Color.Transparent, pixels[OUTSIDE, MIDDLE], effect)
            }
        }

    /** @covers SVG11.15.5.04 */
    @Test
    fun `a region without a width hides the element`() =
        runTest {
            for (width in listOf("0", "-1")) {
                val pixels = pixels("""<filter id="f" width="$width"><feOffset/></filter><rect $BOX filter="url(#f)"/>""")

                assertEquals(Color.Transparent, pixels[MIDDLE, MIDDLE], width)
            }
        }

    @Test
    fun `a CSS blur has no region`() =
        runTest {
            val pixels = pixels("""<rect $BOX style="filter: blur(3px)"/>""")

            assertNotEquals(Color.Transparent, pixels[OUTSIDE, MIDDLE])
        }

    private suspend fun pixels(content: String): PixelMap {
        awaitSkiaRuntime()
        val xml = """<svg viewBox="0 0 40 40">$content</svg>"""
        return VektorRasterizer.rasterize(VektorParser.parse(xml).doc, PixelSize(SIDE, SIDE)).bitmap.toRasterPixelMap()
    }

    private companion object {
        const val SIDE = 40
        const val MIDDLE = 20
        const val INSIDE = 9
        const val OUTSIDE = 6
        const val BOX = """x="10" y="10" width="20" height="20" fill="red""""
    }
}
