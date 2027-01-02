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

private const val SIDE = 100
private const val EDGES = """x="-5e37" y="-5e37" width="1e38" height="1e38""""
private const val SQUARE = """<rect x="25" y="25" width="50" height="50" fill="#0f0"/>"""

/** Masks and filters whose region is close to the largest number there is. */
class HugeRegionTest {
    @Test
    fun aMaskDraws() =
        runTest {
            val mask = """<mask id="m" maskUnits="userSpaceOnUse" $EDGES><rect width="100" height="50" fill="#fff"/></mask>"""
            val pixels = draw("""$mask<g mask="url(#m)">$SQUARE</g>""")
            assertEquals(Color.Green, pixels[50, 40])
            assertEquals(Color.Transparent, pixels[50, 60])
        }

    @Test
    fun aBlurDraws() =
        runTest {
            val filter = """<filter id="f" filterUnits="userSpaceOnUse" $EDGES><feGaussianBlur stdDeviation="2"/></filter>"""
            val pixels = draw("""$filter<g filter="url(#f)">$SQUARE</g>""")
            assertEquals(Color.Green, pixels[50, 50])
            assertEquals(.5f, pixels[25, 50].alpha, .15f)
        }

    @Test
    fun aBlurOfHugeRadiusEnds() =
        runTest {
            for (radius in listOf("1e37px", "1e39px")) {
                assertEquals(SIDE, draw("""<g style="filter:blur($radius)">$SQUARE</g>""").width)
            }
        }
}

private suspend fun draw(content: String): PixelMap {
    awaitSkiaRuntime()
    val doc = VektorParser.parse("""<svg viewBox="0 0 $SIDE $SIDE">$content</svg>""").doc
    return VektorRasterizer.rasterize(doc, PixelSize(SIDE, SIDE)).bitmap.toRasterPixelMap()
}
