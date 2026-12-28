package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import com.parsleyj.vektor.VektorParser
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HugeFilterValuesRenderTest {
    @Test
    fun hugeBlurDrawsLikeCappedBlur() {
        val capped = largeFilterImage("""<feGaussianBlur stdDeviation="1000"/>""")
        val huge = largeFilterImage("""<feGaussianBlur stdDeviation="1e38"/>""")
        assertTrue(capped[10, 30].alpha > 0f)
        assertPixelsEqual(capped, huge)
    }

    @Test
    fun hugeShadowDrawsLikeCappedShadow() {
        val capped = largeFilterImage("""<feDropShadow dx="0" dy="0" stdDeviation="1000"/>""")
        val huge = largeFilterImage("""<feDropShadow dx="0" dy="0" stdDeviation="1e38"/>""")
        assertTrue(capped[10, 30].alpha > 0f)
        assertPixelsEqual(capped, huge)
    }

    @Test
    fun overflowingGradientDrawsLikeDegenerateGradient() {
        assertEquals(gradientPixel("0"), gradientPixel("3e38%"))
    }

    @Test
    fun malformedDeviationReportsIssueAndDrawsUnblurred() {
        val first = parse("""<feGaussianBlur stdDeviation="abc"/>""")
        assertTrue(first.issues.isNotEmpty())
        val unblurred = RenderTestSupport.rasterizeToPixels(parse("""<feGaussianBlur stdDeviation="0"/>""").doc)
        for (value in listOf("1 abc", "1 2 3", "1 2 3 4")) {
            val malformed = parse("""<feGaussianBlur stdDeviation="$value"/>""")
            assertEquals(first.issues.size, malformed.issues.size)
            assertPixelsEqual(unblurred, RenderTestSupport.rasterizeToPixels(malformed.doc))
        }
        assertTrue(parse("""<feGaussianBlur stdDeviation="1 2"/>""").issues.isEmpty())
    }

    @Test
    fun hugeObjectBoundingBoxMorphologyDraws() {
        for (operator in listOf("dilate", "erode")) {
            val capped = boxedFilterImage("""<feMorphology operator="$operator" radius="1e30"/>""")
            val huge = boxedFilterImage("""<feMorphology operator="$operator" radius="3e38"/>""")
            assertPixelsEqual(capped, huge)
            val expected =
                if (operator == "dilate") {
                    Color.Red
                } else {
                    Color.White
                }
            assertEquals(expected, capped[33, 10])
        }
    }

    @Test
    fun overflowingObjectBoundingBoxBlurDrawsLikeCappedBlur() {
        val capped = largeFilterImage("""<feGaussianBlur stdDeviation="1000"/>""", boxed = true)
        val huge = largeFilterImage("""<feGaussianBlur stdDeviation="3e38"/>""", boxed = true)
        assertTrue(capped[10, 30].alpha > 0f)
        assertPixelsEqual(capped, huge)
    }

    @Test
    fun overflowingGradientTransformDrawsLikeDegenerateGradient() {
        assertEquals(transformedGradientPixel("scale(0)"), transformedGradientPixel("scale(3e38)"))
    }

    @Test
    fun tinyConvolutionDivisorDrawsLikeSmallDivisor() {
        val moderate = filterPixel("""<feConvolveMatrix order="1" kernelMatrix="1" divisor="0.001"/>""")
        val tiny = filterPixel("""<feConvolveMatrix order="1" kernelMatrix="1" divisor="1e-40"/>""")
        assertEquals(moderate, tiny)
        assertEquals(Color.Red, tiny)
    }

    private fun parse(primitive: String) =
        runBlocking {
            VektorParser.parse(
                """<svg viewBox="0 0 40 40"><filter id="f">$primitive</filter><rect width="20" height="20" fill="red" filter="url(#f)"/></svg>""",
            )
        }

    private fun filterPixel(primitive: String) = RenderTestSupport.rasterizeToPixels(parse(primitive).doc)[10, 10]

    private fun boxedFilterImage(primitive: String) =
        RenderTestSupport.rasterizeToPixels(
            runBlocking {
                VektorParser
                    .parse(
                        """<svg viewBox="0 0 40 40"><filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="40" height="40" primitiveUnits="objectBoundingBox">$primitive</filter><rect width="20" height="20" fill="red" filter="url(#f)"/></svg>""",
                    ).doc
            },
        )

    private fun largeFilterImage(
        primitive: String,
        boxed: Boolean = false,
    ): PixelMap {
        val units =
            if (boxed) {
                "objectBoundingBox"
            } else {
                "userSpaceOnUse"
            }
        val svg =
            """<svg viewBox="0 0 64 64"><filter id="f" filterUnits="userSpaceOnUse" primitiveUnits="$units" x="-3000" y="-3000" width="6000" height="6000" color-interpolation-filters="sRGB">$primitive</filter><rect x="32" y="-300" width="800" height="600" fill="red" filter="url(#f)"/></svg>"""
        return RenderTestSupport.rasterizeToPixels(runBlocking { VektorParser.parse(svg).doc }, background = Color.Transparent)
    }

    private fun assertPixelsEqual(
        expected: PixelMap,
        actual: PixelMap,
    ) {
        assertEquals(expected.width, actual.width)
        assertEquals(expected.height, actual.height)
        for (y in 0 until expected.height) {
            for (x in 0 until expected.width) {
                assertEquals(expected[x, y], actual[x, y], "pixel ($x, $y)")
            }
        }
    }

    private fun transformedGradientPixel(transform: String) =
        RenderTestSupport.rasterizeToPixels(
            runBlocking {
                VektorParser
                    .parse(
                        """<svg viewBox="0 0 40 40"><linearGradient id="g" x1="3e38" gradientTransform="$transform"><stop stop-color="red"/><stop offset="1" stop-color="blue"/></linearGradient><rect width="20" height="20" fill="url(#g)"/></svg>""",
                    ).doc
            },
        )[10, 10]

    private fun gradientPixel(x: String) =
        RenderTestSupport.rasterizeToPixels(
            runBlocking {
                VektorParser
                    .parse(
                        """<svg viewBox="0 0 40 40"><linearGradient id="g" gradientUnits="userSpaceOnUse" x1="$x" x2="0"><stop stop-color="red"/><stop offset="1" stop-color="blue"/></linearGradient><rect width="20" height="20" fill="url(#g)"/></svg>""",
                    ).doc
            },
        )[10, 10]
}
