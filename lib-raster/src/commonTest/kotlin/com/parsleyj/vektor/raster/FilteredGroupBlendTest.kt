package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Cyan over yellow through a filter that changes nothing: multiplied it is green, painted over it is cyan. */
class FilteredGroupBlendTest {
    @Test
    fun aFilteredGroupBlendsWithWhatIsBehindIt() =
        runTest {
            val pixels = render(content = """<g filter="url(#f)" style="mix-blend-mode:multiply">$CYAN</g>""")
            assertColor(expected = Color.Green, pixels = pixels, x = 30)
        }

    @Test
    fun theOpacityOfABlendedFilteredGroupAppliesOnce() =
        runTest {
            val pixels =
                render(content = """<g filter="url(#f)" style="mix-blend-mode:multiply" opacity=".5">$CYAN</g>""")
            assertColor(expected = Color(red = .5f, green = 1f, blue = 0f), pixels = pixels, x = 30)
        }

    @Test
    fun aFilteredGroupBlendsInsideAClippedGroup() =
        runTest {
            val pixels =
                render(
                    content = """<clipPath id="c"><rect width="30" height="60"/></clipPath>
                       <g clip-path="url(#c)"><g filter="url(#f)" style="mix-blend-mode:multiply" opacity=".5">$CYAN</g></g>""",
                )
            assertColor(expected = Color(red = .5f, green = 1f, blue = 0f), pixels = pixels, x = 15)
            assertColor(expected = Color.Yellow, pixels = pixels, x = 45)
        }

    @Test
    fun aFilteredGroupWithoutABlendModePaintsOver() =
        runTest {
            assertColor(expected = Color.Cyan, pixels = render(content = """<g filter="url(#f)">$CYAN</g>"""), x = 30)
            assertColor(
                expected = Color(red = .5f, green = 1f, blue = .5f),
                pixels = render(content = """<g filter="url(#f)" opacity=".5">$CYAN</g>"""),
                x = 30,
            )
        }
}

private const val CYAN = """<rect width="60" height="60" fill="#0ff"/>"""

private suspend fun render(content: String): PixelMap {
    awaitSkiaRuntime()
    return VektorRasterizer
        .rasterizeSvg(
            xml = """<svg viewBox="0 0 60 60">
               <filter id="f" color-interpolation-filters="sRGB"><feOffset dx="0" dy="0"/></filter>
               <rect width="60" height="60" fill="#ff0"/>$content</svg>""",
            size = PixelSize(width = 60, height = 60),
        ).bitmap
        .toRasterPixelMap()
}

private fun assertColor(
    expected: Color,
    pixels: PixelMap,
    x: Int,
) {
    val actual = pixels[x, 30]
    assertEquals(expected = expected.red, actual = actual.red, absoluteTolerance = .01f, message = "red of $actual")
    assertEquals(
        expected = expected.green,
        actual = actual.green,
        absoluteTolerance = .01f,
        message = "green of $actual",
    )
    assertEquals(expected = expected.blue, actual = actual.blue, absoluteTolerance = .01f, message = "blue of $actual")
}
