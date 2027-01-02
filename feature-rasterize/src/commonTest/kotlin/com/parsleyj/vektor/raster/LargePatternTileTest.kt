package com.parsleyj.vektor.raster

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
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
            assertLine(pixels = draw(tile = LINE, shape = """width="1000" height="1000" fill="url(#p)""""))
        }

    @Test
    fun aTurnedLargeTileIsSharp() =
        runTest {
            val turned =
                LINE
                    .replace(
                        oldValue = "x=\"5\"",
                        newValue = "y=\"5\"",
                    ).replace(oldValue = "width=\".2\" height=\"1000\"", newValue = "width=\"1000\" height=\".2\"")
            val shape = """width="1000" height="1000" fill="url(#p)""""
            assertLine(pixels = draw(tile = turned, shape = shape, transform = "rotate(90) scale(1 -1)"))
        }

    @Test
    fun largeTilesMeetWithoutAGap() =
        runTest {
            // The tiles meet at 5.017 units, which is not on a whole pixel.
            val pixels = draw(tile = LINE, shape = """width="100" height="100" fill="url(#p)"""", origin = 5.017f)
            for (x in 90..110) {
                val pixel = pixels[x, x]
                assertEquals(expected = 1f, actual = pixel.alpha, message = "alpha at $x")
                assertEquals(expected = 1f, actual = pixel.green, message = "green at $x")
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
                val pixels = draw(tile = tile, shape = shape, view = "translate(100.4 100.4) $view")
                assertEquals(
                    expected = 1f,
                    actual = leastGreen(pixels = pixels),
                    absoluteTolerance = SEAM_ERROR,
                    message = view,
                )
            }
        }

    @Test
    fun aLargeTileKeepsToItsShapeAndOpacity() =
        runTest {
            val pixels =
                draw(tile = LINE, shape = """x="2" y="2" width="5" height="500" fill="url(#p)" fill-opacity=".5"""")
            assertEquals(expected = Color.Transparent, actual = pixels[38, 100])
            assertEquals(expected = Color.Transparent, actual = pixels[142, 100])
            assertEquals(expected = .5f, actual = pixels[60, 100].alpha, absoluteTolerance = .01f)
            assertEquals(expected = .5f, actual = pixels[102, 100].alpha, absoluteTolerance = .01f)
            assertEquals(expected = 1f, actual = pixels[102, 100].blue)
        }

    @Test
    fun aStrokeTakesALargeTile() =
        runTest {
            val pixels =
                draw(
                    tile = LINE,
                    shape = """x="5" y="5" width="800" height="800" fill="none" stroke="url(#p)" stroke-width="2"""",
                )
            assertEquals(expected = Color.Green, actual = pixels[90, 150])
            assertEquals(expected = Color.Blue, actual = pixels[102, 150])
            assertEquals(expected = Color.Transparent, actual = pixels[70, 150])
            assertEquals(expected = Color.Transparent, actual = pixels[130, 150])
        }

    @Test
    fun aShapeOfManyLargeTilesShowsThemLessSharp() =
        runTest {
            val wide = """<rect width="1000" height="1000" fill="#0f0"/><rect x="4" width="3" height="1000" fill="#00f"/>"""
            val pixels = draw(tile = wide, shape = """width="20000" height="20000" fill="url(#p)"""")
            assertEquals(expected = Color.Green, actual = pixels[60, 100])
            assertEquals(expected = Color.Blue, actual = pixels[110, 100])
            assertEquals(expected = Color.Green, actual = pixels[160, 100])
        }
}

/** The pixels on both sides of the line's edges have the full colour, but for Float noise. */
private fun assertLine(pixels: PixelMap) {
    for (y in listOf(20, 100, 180)) {
        assertEquals(expected = 1f, actual = pixels[99, y].green, absoluteTolerance = .01f)
        assertEquals(expected = 1f, actual = pixels[100, y].blue, absoluteTolerance = .01f)
        assertEquals(expected = 1f, actual = pixels[103, y].blue, absoluteTolerance = .01f)
        assertEquals(expected = 1f, actual = pixels[104, y].green, absoluteTolerance = .01f)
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
    val doc = VektorParser.parse(xml = """<svg viewBox="0 0 $SIDE $SIDE">$content</svg>""").doc
    val tree = VektorRasterizer.prepareSvgUnloaded(document = doc).canvasTree(fit = Affine.identity())
    val bitmap = ImageBitmap(width = SIDE, height = SIDE)
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = Canvas(image = bitmap),
        size = Size(width = SIDE.toFloat(), height = SIDE.toFloat()),
    ) {
        drawTree(scope = this, tree = tree, textMeasurer = testTextMeasurer())
    }
    return bitmap.toPixelMap()
}
