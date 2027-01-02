package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Cyan over yellow through a filter that changes nothing: multiplied it is green, painted over it is cyan. */
class FilteredGroupBlendTest {
    @Test
    fun aFilteredGroupBlendsWithWhatIsBehindIt() =
        runTest {
            val pixels = render("""<g filter="url(#f)" style="mix-blend-mode:multiply">$CYAN</g>""")
            assertColor(Color.Green, pixels, x = 30)
        }

    @Test
    fun theOpacityOfABlendedFilteredGroupAppliesOnce() =
        runTest {
            val pixels = render("""<g filter="url(#f)" style="mix-blend-mode:multiply" opacity=".5">$CYAN</g>""")
            assertColor(Color(red = .5f, green = 1f, blue = 0f), pixels, x = 30)
        }

    @Test
    fun aFilteredGroupBlendsInsideAClippedGroup() =
        runTest {
            val pixels =
                render(
                    """<clipPath id="c"><rect width="30" height="60"/></clipPath>
                       <g clip-path="url(#c)"><g filter="url(#f)" style="mix-blend-mode:multiply" opacity=".5">$CYAN</g></g>""",
                )
            assertColor(Color(red = .5f, green = 1f, blue = 0f), pixels, x = 15)
            assertColor(Color.Yellow, pixels, x = 45)
        }

    @Test
    fun aFilteredGroupWithoutABlendModePaintsOver() =
        runTest {
            assertColor(Color.Cyan, render("""<g filter="url(#f)">$CYAN</g>"""), x = 30)
            assertColor(Color(red = .5f, green = 1f, blue = .5f), render("""<g filter="url(#f)" opacity=".5">$CYAN</g>"""), x = 30)
        }
}

private const val CYAN = """<rect width="60" height="60" fill="#0ff"/>"""

private suspend fun render(content: String): PixelMap {
    awaitSkiaRuntime()
    return VektorRasterizer
        .rasterizeSvg(
            """<svg viewBox="0 0 60 60">
               <filter id="f" color-interpolation-filters="sRGB"><feOffset dx="0" dy="0"/></filter>
               <rect width="60" height="60" fill="#ff0"/>$content</svg>""",
            PixelSize(60, 60),
        ).bitmap.toRasterPixelMap()
}

private fun assertColor(
    expected: Color,
    pixels: PixelMap,
    x: Int,
) {
    val actual = pixels[x, 30]
    assertEquals(expected.red, actual.red, .01f, "red of $actual")
    assertEquals(expected.green, actual.green, .01f, "green of $actual")
    assertEquals(expected.blue, actual.blue, .01f, "blue of $actual")
}
