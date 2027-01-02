package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.RasterizeResult
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.Severity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewportBrushTest {
    private val stops = """<stop stop-color="red"/><stop offset="1" stop-color="blue"/>"""

    @Test
    fun boundingBoxGradientSpansTheOffsetViewport() =
        runTest {
            checkGradient("""<linearGradient id="a">$stops</linearGradient>""")
        }

    @Test
    fun userSpaceGradientUsesItsOwnEndpoints() =
        runTest {
            checkGradient("""<linearGradient id="a" gradientUnits="userSpaceOnUse" x1="20" x2="100">$stops</linearGradient>""")
        }

    @Test
    fun repeatingPatternUsesTheViewportBoxAndOpacity() =
        runTest {
            val result =
                render(
                    """<pattern id="a" width=".25" height="1" patternContentUnits="objectBoundingBox">
                       <rect width=".125" height="1" fill="red"/></pattern>""",
                )
            val pixels = result.bitmap.toRasterPixelMap()
            assertEquals(.5f, pixels[5, 10].alpha, .01f)
            assertEquals(1f, pixels[5, 10].red, .01f)
            assertEquals(0f, pixels[15, 10].alpha)
            assertEquals(pixels[5, 10], pixels[65, 10])
            assertTrue(result.issues.isEmpty(), result.issues.toString())
        }

    /** @covers SVG11.13.2.3.03 */
    @Test
    fun invalidRadialGradientOnlyWarnsAboutItsRadius() =
        runTest {
            val result = render("""<radialGradient id="a" r="-1">$stops</radialGradient>""")
            val issue = result.issues.single()
            assertEquals(Severity.Warning, issue.severity)
            assertTrue("url(#a)" in issue.message && "negative radius" in issue.message, issue.message)
            assertEquals(0f, result.bitmap.toRasterPixelMap()[40, 10].alpha)
        }

    private suspend fun checkGradient(definition: String) {
        val result = render(definition)
        val pixels = result.bitmap.toRasterPixelMap()
        assertTrue(pixels[2, 10].red > .9f && pixels[77, 10].blue > .9f)
        assertEquals(.5f, pixels[40, 10].alpha, .01f)
        assertTrue(result.issues.isEmpty(), result.issues.toString())
    }

    private suspend fun render(definition: String): RasterizeResult {
        awaitSkiaRuntime()
        return VektorRasterizer.rasterizeSvg(
            """<svg viewBox="20 10 80 20" viewport-fill="url(#a)" viewport-fill-opacity=".5">$definition</svg>""",
            PixelSize(80, 20),
        )
    }
}
