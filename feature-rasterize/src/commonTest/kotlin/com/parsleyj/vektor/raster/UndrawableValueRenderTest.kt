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

/** Finite numbers from which the graphics library cannot make a shader, a dash pattern or a filter. */
class UndrawableValueRenderTest {
    @Test
    fun `the rest of the drawing is drawn beside a value that is too large or too small`() =
        runTest {
            val stops = """<stop stop-color="red"/><stop offset="1" stop-color="blue"/>"""
            val gradients =
                listOf(
                    """<linearGradient id="p" gradientUnits="userSpaceOnUse" x1="3.4e38" x2="-3.4e38">$stops</linearGradient>""",
                    """<linearGradient id="p" y1="3.4e38" gradientTransform="scale(3.4e38)">$stops</linearGradient>""",
                    """<linearGradient id="p" gradientTransform="translate(3.4e38) scale(1e-3)">$stops</linearGradient>""",
                    """<linearGradient id="p" gradientTransform="rotate(30) scale(1e-7)">$stops</linearGradient>""",
                    """<radialGradient id="p" gradientUnits="userSpaceOnUse" cx="3.4e38" fx="-3.4e38" r="9">$stops</radialGradient>""",
                    """<radialGradient id="p" fx="0" gradientTransform="scale(3.4e38)">$stops</radialGradient>""",
                    """<linearGradient id="p" gradientTransform="matrix(1 1 1 1.00000001 0 0)">$stops</linearGradient>""",
                ).map { "$it<rect width='20' height='20' fill='url(#p)'/>" }
            val turnedOnHairline =
                """<linearGradient id="p" gradientTransform="rotate(90)">$stops</linearGradient>
                <path d="M0 0L20 5.6e-14" stroke="url(#p)" stroke-width="9"/>"""
            val dashes =
                listOf("3.4e38 3.4e38", "3.4e38").map { """<path d="M0 9H20" stroke="red" stroke-dasharray="$it"/>""" }
            val filters =
                listOf(
                    """<filter id="p"><feFlood width="-1"/><feTile/></filter>""",
                    """<filter id="p"><feFlood x="-3.4e38" width="3.4e38"/><feTile/></filter>""",
                    """<filter id="p" x="3.4e38"><feFlood/><feTile/></filter>""",
                    """<filter id="p" x="-3.4e38" width="3.4e38"><feFlood/><feTile/></filter>""",
                    """<filter id="p" width="-1"><feFlood/><feTile/></filter>""",
                    """<filter id="p"><feSpecularLighting><feSpotLight x="3.4e38" pointsAtX="-3.4e38"/></feSpecularLighting></filter>""",
                    """<filter id="p"><feDiffuseLighting><feSpotLight x="3.4e38" pointsAtX="-3.4e38"/></feDiffuseLighting></filter>""",
                    """<filter id="p"><feComponentTransfer><feFuncG type="table" tableValues="3.4e38 -3.4e38"/></feComponentTransfer></filter>""",
                ).map { "$it<rect width='20' height='20' filter='url(#p)'/>" }
            val inBoxes =
                listOf(
                    """<feOffset dx="3.4e38"/>""",
                    """<feGaussianBlur stdDeviation="3.4e38"/>""",
                    """<feDropShadow dx="3.4e38" stdDeviation="3.4e38"/>""",
                    """<feDisplacementMap scale="3.4e38"/>""",
                    """<feMorphology radius="3.4e38"/>""",
                ).map {
                    """<filter id="p" primitiveUnits="objectBoundingBox">$it</filter><rect width="7" height="7" filter="url(#p)"/>"""
                }
            val inTallBoxes =
                listOf("""<feGaussianBlur stdDeviation="0"/>""", """<feDisplacementMap scale="0"/>""").map {
                    """<filter id="p" primitiveUnits="objectBoundingBox">$it</filter><rect width="7" height="1e20" filter="url(#p)"/>"""
                }
            val hugeSubject =
                """<filter id="p" primitiveUnits="objectBoundingBox" width="1e-30"><feSpecularLighting><fePointLight/></feSpecularLighting></filter>
                <rect width="3.4e38" height="20" filter="url(#p)"/>"""

            val failing =
                (gradients + turnedOnHairline + dashes + filters + inBoxes + inTallBoxes + hugeSubject).filter { content ->
                    runCatching { pixels(content = content)[LAST, LAST] }.getOrNull() != Color.Green
                }
            assertEquals(expected = emptyList(), actual = failing)
        }

    @Test
    fun `a gradient on a line that is almost flat is drawn`() =
        runTest {
            val gradient = """<linearGradient id="p"><stop stop-color="red"/><stop offset="1" stop-color="red"/></linearGradient>"""
            val pixels = pixels(content = """$gradient<path d="M0 0L20 5.6e-14" stroke="url(#p)" stroke-width="9"/>""")

            assertEquals(expected = Color.Red, actual = pixels[MIDDLE, 1])
        }

    @Test
    fun `a dash too long to add up makes a solid line`() =
        runTest {
            val pixels =
                pixels(
                    content = """<path d="M0 10H20" stroke="red" stroke-width="8" stroke-dasharray="3.4e38 3.4e38"/>""",
                )

            assertEquals(expected = Color.Red, actual = pixels[2, MIDDLE])
            assertEquals(expected = Color.Red, actual = pixels[17, MIDDLE])
        }

    @Test
    fun `a filter primitive with a negative size gives nothing`() =
        runTest {
            val pixels =
                pixels(
                    content = """<filter id="p"><feFlood flood-color="red" width="-5"/></filter><rect width="20" height="20" filter="url(#p)"/>""",
                )

            assertEquals(expected = Color.Transparent, actual = pixels[MIDDLE, MIDDLE])
        }

    private suspend fun pixels(content: String): PixelMap {
        val xml = """<svg viewBox="0 0 40 40">$content<rect x="30" y="30" width="10" height="10" fill="#0f0"/></svg>"""
        return VektorRasterizer
            .rasterize(
                document = VektorParser.parse(xml = xml).doc,
                size =
                    PixelSize(
                        width =
                            LAST + 1,
                        height = LAST + 1,
                    ),
            ).bitmap
            .toRasterPixelMap()
    }

    private companion object {
        const val LAST = 39
        const val MIDDLE = 10
    }
}
