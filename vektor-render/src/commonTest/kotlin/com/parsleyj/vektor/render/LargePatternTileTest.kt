package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SIDE = 200

/** A tile of 1,000 units: at [ZOOM] it has 20,000 pixels on each side, far more than a bitmap may have. */
private const val ZOOM = 20

/** A line of four pixels at [ZOOM], from pixel 100 to 104, on green. */
private const val LINE =
    """<rect width="1000" height="1000" fill="#0f0"/><rect x="5" width=".2" height="1000" fill="#00f"/>"""

/** Pattern tiles above the limit on temporary bitmaps. */
class LargePatternTileTest {
    @Test
    fun aLargeTileIsAsSharpAsTheSameShapesWithoutAPattern() =
        runTest {
            assertLine(draw(LINE, """width="1000" height="1000" fill="url(#p)""""))
        }

    @Test
    fun aTurnedLargeTileIsSharp() =
        runTest {
            val turned = LINE.replace("x=\"5\"", "y=\"5\"").replace("width=\".2\" height=\"1000\"", "width=\"1000\" height=\".2\"")
            val shape = """width="1000" height="1000" fill="url(#p)""""
            assertLine(draw(turned, shape, transform = "rotate(90) scale(1 -1)"))
        }

    @Test
    fun largeTilesMeetWithoutAGap() =
        runTest {
            // The tiles meet at 5.017 units, which is not on a whole pixel.
            val pixels = draw(LINE, """width="100" height="100" fill="url(#p)"""", origin = 5.017f)
            for (x in 90..110) {
                val pixel = pixels[x, x]
                assertEquals(1f, pixel.alpha, "alpha at $x")
                assertEquals(1f, pixel.green, "green at $x")
            }
        }

    @Test
    fun aLargeTileKeepsToItsShapeAndOpacity() =
        runTest {
            val pixels = draw(LINE, """x="2" y="2" width="5" height="500" fill="url(#p)" fill-opacity=".5"""")
            assertEquals(Color.Transparent, pixels[38, 100])
            assertEquals(Color.Transparent, pixels[142, 100])
            assertEquals(.5f, pixels[60, 100].alpha, .01f)
            assertEquals(.5f, pixels[102, 100].alpha, .01f)
            assertEquals(1f, pixels[102, 100].blue)
        }

    @Test
    fun aStrokeTakesALargeTile() =
        runTest {
            val pixels = draw(LINE, """x="5" y="5" width="800" height="800" fill="none" stroke="url(#p)" stroke-width="2"""")
            assertEquals(Color.Green, pixels[90, 150])
            assertEquals(Color.Blue, pixels[102, 150])
            assertEquals(Color.Transparent, pixels[70, 150])
            assertEquals(Color.Transparent, pixels[130, 150])
        }

    @Test
    fun aShapeOfManyLargeTilesShowsThemLessSharp() =
        runTest {
            val wide = """<rect width="1000" height="1000" fill="#0f0"/><rect x="4" width="3" height="1000" fill="#00f"/>"""
            val pixels = draw(wide, """width="20000" height="20000" fill="url(#p)"""")
            assertEquals(Color.Green, pixels[60, 100])
            assertEquals(Color.Blue, pixels[110, 100])
            assertEquals(Color.Green, pixels[160, 100])
        }
}

/** The pixels on both sides of the line's edges have the full colour, but for Float noise. */
private fun assertLine(pixels: PixelMap) {
    for (y in listOf(20, 100, 180)) {
        assertEquals(1f, pixels[99, y].green, .01f)
        assertEquals(1f, pixels[100, y].blue, .01f)
        assertEquals(1f, pixels[103, y].blue, .01f)
        assertEquals(1f, pixels[104, y].green, .01f)
    }
}

private suspend fun draw(
    tile: String,
    shape: String,
    transform: String = "scale(1)",
    origin: Float = 0f,
): PixelMap {
    awaitSkiaRuntime()
    val pattern =
        """<pattern id="p" x="$origin" y="$origin" width="1000" height="1000" patternUnits="userSpaceOnUse"
            patternTransform="$transform">$tile</pattern>"""
    val content = """$pattern<g transform="scale($ZOOM)"><rect $shape/></g>"""
    val doc = VektorParser.parse("""<svg viewBox="0 0 $SIDE $SIDE">$content</svg>""").doc
    val tree = VektorRasterizer.prepareSvgUnloaded(doc).canvasTree(Affine.identity())
    val bitmap = ImageBitmap(SIDE, SIDE)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(SIDE.toFloat(), SIDE.toFloat())) {
        VektorRasterizer.draw(this, tree, textMeasurer = testTextMeasurer())
    }
    return bitmap.toPixelMap()
}
