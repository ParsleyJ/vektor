package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterizeResult
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.Severity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewportBrushTest {
    private val stops = """<stop stop-color="red"/><stop offset="1" stop-color="blue"/>"""

    @Test
    fun boundingBoxGradientSpansTheOffsetViewport() =
        runTest {
            checkGradient(definition = """<linearGradient id="a">$stops</linearGradient>""")
        }

    @Test
    fun userSpaceGradientUsesItsOwnEndpoints() =
        runTest {
            checkGradient(
                definition = """<linearGradient id="a" gradientUnits="userSpaceOnUse" x1="20" x2="100">$stops</linearGradient>""",
            )
        }

    @Test
    fun repeatingPatternUsesTheViewportBoxAndOpacity() =
        runTest {
            val result =
                render(
                    definition = """<pattern id="a" width=".25" height="1" patternContentUnits="objectBoundingBox">
                       <rect width=".125" height="1" fill="red"/></pattern>""",
                )
            val pixels = result.bitmap.toRasterPixelMap()
            assertEquals(expected = .5f, actual = pixels[5, 10].alpha, absoluteTolerance = .01f)
            assertEquals(expected = 1f, actual = pixels[5, 10].red, absoluteTolerance = .01f)
            assertEquals(expected = 0f, actual = pixels[15, 10].alpha)
            assertEquals(expected = pixels[5, 10], actual = pixels[65, 10])
            assertTrue(actual = result.issues.isEmpty(), message = result.issues.toString())
        }

    /** @covers SVG11.13.2.3.03 */
    @Test
    fun invalidRadialGradientOnlyWarnsAboutItsRadius() =
        runTest {
            val result = render(definition = """<radialGradient id="a" r="-1">$stops</radialGradient>""")
            val issue = result.issues.single()
            assertEquals(expected = Severity.Warning, actual = issue.severity)
            assertTrue(
                actual = "url(#a)" in issue.message && "negative radius" in issue.message,
                message = issue.message,
            )
            assertEquals(expected = 0f, actual = result.bitmap.toRasterPixelMap()[40, 10].alpha)
        }

    private suspend fun checkGradient(definition: String) {
        val result = render(definition = definition)
        val pixels = result.bitmap.toRasterPixelMap()
        assertTrue(actual = pixels[2, 10].red > .9f && pixels[77, 10].blue > .9f)
        assertEquals(expected = .5f, actual = pixels[40, 10].alpha, absoluteTolerance = .01f)
        assertTrue(actual = result.issues.isEmpty(), message = result.issues.toString())
    }

    private suspend fun render(definition: String): RasterizeResult {
        awaitSkiaRuntime()
        return VektorRasterizer.rasterizeSvg(
            xml = """<svg viewBox="20 10 80 20" viewport-fill="url(#a)" viewport-fill-opacity=".5">$definition</svg>""",
            size = PixelSize(width = 80, height = 20),
        )
    }
}
