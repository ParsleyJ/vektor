package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The box of a `<symbol>` cuts its content, not what a filter on it or on the `<use>` makes of that. */
class FilteredSymbolTest {
    @Test
    fun `a shadow outside the box of the symbol is drawn`() =
        runTest {
            for (pixels in listOf(
                drawn(use = SHADOW),
                drawn(symbol = """style="filter: drop-shadow(10px 0 0 #00f)""""),
            )) {
                assertEquals(
                    expected = 1f,
                    actual = pixels[60, 60].red,
                    absoluteTolerance = 0.05f,
                    message = "the symbol",
                )
                assertEquals(
                    expected = 1f,
                    actual = pixels[100, 60].blue,
                    absoluteTolerance = 0.05f,
                    message = "its shadow",
                )
                assertEquals(
                    expected = 0f,
                    actual = pixels[60, 85].alpha,
                    absoluteTolerance = 0.05f,
                    message = "what the box of the symbol cuts",
                )
                assertEquals(
                    expected = 0f,
                    actual = pixels[100, 85].alpha,
                    absoluteTolerance = 0.05f,
                    message = "the shadow of that",
                )
            }
        }

    @Test
    fun `a clip path on the use cuts the shadow too`() =
        runTest {
            val pixels = drawn(use = """$SHADOW clip-path="url(#c)"""")
            assertEquals(expected = 1f, actual = pixels[60, 60].red, absoluteTolerance = 0.05f, message = "the symbol")
            assertEquals(
                expected = 1f,
                actual = pixels[90, 60].blue,
                absoluteTolerance = 0.05f,
                message = "the shadow inside the clip",
            )
            assertEquals(
                expected = 0f,
                actual = pixels[110, 60].alpha,
                absoluteTolerance = 0.05f,
                message = "the shadow outside it",
            )
        }

    @Test
    fun `a filtered symbol with a flat box draws nothing`() =
        runTest {
            for (size in listOf("""width="0" height="40"""", """width="1e-30" height="1e30"""")) {
                assertEquals(
                    expected = 0f,
                    actual = drawn(use = SHADOW, size = size)[60, 60].alpha,
                    absoluteTolerance = 0.05f,
                    message = size,
                )
            }
        }

    private suspend fun drawn(
        use: String = "",
        symbol: String = "",
        size: String = """width="40" height="40"""",
    ): PixelMap {
        awaitSkiaRuntime()
        val svg =
            """
            <svg viewBox="0 0 200 200">
              <clipPath id="c"><rect width="60" height="200"/></clipPath>
              <symbol id="s" viewBox="0 0 10 10" $symbol><rect width="10" height="20" fill="#f00"/></symbol>
              <use href="#s" x="40" y="40" $size $use/>
            </svg>
            """.trimIndent()
        return VektorRasterizer
            .rasterize(document = VektorParser.parse(xml = svg).doc, size = PixelSize(width = 200, height = 200))
            .bitmap
            .toRasterPixelMap()
    }
}

private const val SHADOW = """style="filter: drop-shadow(40px 0 0 #00f)""""
