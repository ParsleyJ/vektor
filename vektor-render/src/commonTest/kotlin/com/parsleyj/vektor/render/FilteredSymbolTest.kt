package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The box of a `<symbol>` cuts its content, not what a filter on it or on the `<use>` makes of that. */
class FilteredSymbolTest {
    @Test
    fun `a shadow outside the box of the symbol is drawn`() =
        runTest {
            for (pixels in listOf(drawn(use = SHADOW), drawn(symbol = """style="filter: drop-shadow(10px 0 0 #00f)""""))) {
                assertEquals(1f, pixels[60, 60].red, 0.05f, "the symbol")
                assertEquals(1f, pixels[100, 60].blue, 0.05f, "its shadow")
                assertEquals(0f, pixels[60, 85].alpha, 0.05f, "what the box of the symbol cuts")
                assertEquals(0f, pixels[100, 85].alpha, 0.05f, "the shadow of that")
            }
        }

    @Test
    fun `a clip path on the use cuts the shadow too`() =
        runTest {
            val pixels = drawn(use = """$SHADOW clip-path="url(#c)"""")
            assertEquals(1f, pixels[60, 60].red, 0.05f, "the symbol")
            assertEquals(1f, pixels[90, 60].blue, 0.05f, "the shadow inside the clip")
            assertEquals(0f, pixels[110, 60].alpha, 0.05f, "the shadow outside it")
        }

    @Test
    fun `a filtered symbol with a flat box draws nothing`() =
        runTest {
            for (size in listOf("""width="0" height="40"""", """width="1e-30" height="1e30"""")) {
                assertEquals(0f, drawn(use = SHADOW, size = size)[60, 60].alpha, 0.05f, size)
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
            .rasterize(VektorParser.parse(svg).doc, PixelSize(200, 200))
            .bitmap.toRasterPixelMap()
    }
}

private const val SHADOW = """style="filter: drop-shadow(40px 0 0 #00f)""""
