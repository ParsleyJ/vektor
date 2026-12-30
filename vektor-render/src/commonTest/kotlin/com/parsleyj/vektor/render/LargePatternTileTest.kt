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

/** Skia rounds how much of a pixel a slanted clip covers to about 1/16. */
private const val SEAM_ERROR = .07f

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

    /** Four tiles meet at 100.4 pixels each way. */
    @Test
    fun largeTilesOfAStretchedOrSlantedShapeMeetWithoutAGap() =
        runTest {
            val tile = """<rect width="1000" height="1000" fill="#0f0"/>"""
            val shape = """x="-900" y="-900" width="1800" height="1800" fill="url(#p)""""
            val views = listOf("scale(80 10)", "scale(200 2)", "rotate(45) scale(60 10)", "scale(20) skewX(70)")
            for (view in views) {
                val pixels = draw(tile, shape, view = "translate(100.4 100.4) $view")
                assertEquals(1f, leastGreen(pixels), SEAM_ERROR, view)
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

/** How much of a pixel is green, where it is least. */
private fun leastGreen(pixels: PixelMap): Float =
    (0 until SIDE).minOf { y -> (0 until SIDE).minOf { x -> pixels[x, y].alpha * pixels[x, y].green } }

private suspend fun draw(
    tile: String,
    shape: String,
    transform: String = "scale(1)",
    origin: Float = 0f,
    view: String = "scale($ZOOM)",
): PixelMap {
    awaitSkiaRuntime()
    val pattern =
        """<pattern id="p" x="$origin" y="$origin" width="1000" height="1000" patternUnits="userSpaceOnUse"
            patternTransform="$transform">$tile</pattern>"""
    val content = """$pattern<g transform="$view"><rect $shape/></g>"""
    val doc = VektorParser.parse("""<svg viewBox="0 0 $SIDE $SIDE">$content</svg>""").doc
    val tree = VektorRasterizer.prepareSvgUnloaded(doc).canvasTree(Affine.identity())
    val bitmap = ImageBitmap(SIDE, SIDE)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(SIDE.toFloat(), SIDE.toFloat())) {
        VektorRasterizer.draw(this, tree, textMeasurer = testTextMeasurer())
    }
    return bitmap.toPixelMap()
}
