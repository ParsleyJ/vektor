package com.parsleyj.vektor.render

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import android.graphics.Color as AndroidColor

private const val SIDE = HARDWARE_PICTURE_SIDE
private const val LEVELS = 255

/** Coverage of a blurred edge one sigma inside the shape, on the edge, and one sigma outside. */
private val EDGE_COVERAGE = listOf(0.841, 0.5, 0.159)

/** Filters on both canvases of a device: the software one of `rasterize` and the hardware one of the screen. */
class AndroidEffectTest {
    @Test
    fun `a blur spreads an edge by its standard deviation`() =
        runTest {
            for (sigma in listOf(2, 10, 30)) {
                val filter = """<feGaussianBlur stdDeviation="$sigma"/>"""
                onBothCanvases(
                    """${filter(filter)}<rect x="-300" y="-300" width="400" height="800" filter="url(#f)"/>""",
                ) { name, picture ->
                    assertEdge("$name, sigma $sigma", picture, sigma)
                }
            }
        }

    @Test
    fun `a drop shadow is as soft as a blur`() =
        runTest {
            val filter = """<feDropShadow dx="300" dy="0" stdDeviation="10" flood-color="#000"/>"""
            onBothCanvases("""${filter(filter)}<rect x="-500" y="-300" width="300" height="800" filter="url(#f)"/>""") { name, picture ->
                assertEdge(name, picture, sigma = 10)
            }
        }

    @Test
    fun `a colour matrix acts before the opacity`() =
        runTest {
            val filter = """<feColorMatrix type="matrix" values="0 0 0 0 1  0 0 0 0 0  0 0 0 0 0  0 0 0 2 0"/>"""
            onBothCanvases("""${filter(filter)}<rect width="$SIDE" height="$SIDE" opacity=".5" filter="url(#f)"/>""") { name, picture ->
                val pixel = picture.getPixel(SIDE / 2, SIDE / 2)
                assertEquals(LEVELS, AndroidColor.red(pixel), name)
                assertEquals(LEVELS / 2.0, AndroidColor.alpha(pixel).toDouble(), 2.0, name)
            }
        }
}

private fun filter(primitive: String): String =
    """<filter id="f" filterUnits="userSpaceOnUse" x="-600" y="-300" width="1200" height="800">$primitive</filter>"""

/** The left edge of the clear part stands in the middle of the picture. */
private fun assertEdge(
    name: String,
    picture: Bitmap,
    sigma: Int,
) {
    val coverages = listOf(-sigma, 0, sigma).map { AndroidColor.alpha(picture.getPixel(SIDE / 2 + it, SIDE / 2)) / LEVELS.toDouble() }
    EDGE_COVERAGE.zip(coverages).forEach { edge ->
        // A pixel is half a unit away from the place that is asked for.
        assertEquals(edge.first, edge.second, 0.02 + 0.2 / sigma, "$name: $coverages")
    }
}

private suspend fun onBothCanvases(
    content: String,
    check: (String, Bitmap) -> Unit,
) {
    val doc = VektorParser.parse("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $SIDE $SIDE">$content</svg>""").doc
    check("software", VektorRasterizer.rasterize(doc, IntSize(SIDE, SIDE)).bitmap.asAndroidBitmap())
    val prepared = VektorRasterizer.prepareSvgUnloaded(doc)
    val picture =
        hardwarePicture { canvas ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(canvas), Size(SIDE.toFloat(), SIDE.toFloat())) {
                prepared.draw(this, Affine.identity(), testTextMeasurer())
            }
        }
    check("hardware", picture)
}
