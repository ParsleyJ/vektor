package com.parsleyj.vektor.raster

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import android.graphics.Color as AndroidColor

private const val SIDE = HARDWARE_PICTURE_SIDE
private const val LEVELS = 255

/** The edges of a region of 100,000 units around the picture. */
private const val LARGE_REGION = """x="-50000" y="-50000" width="100000" height="100000""""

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
            onBothCanvases(
                """${filter(filter)}<rect x="-500" y="-300" width="300" height="800" filter="url(#f)"/>""",
            ) { name, picture ->
                assertEdge(name, picture, sigma = 10)
            }
        }

    @Test
    fun `the edge of the filter region fades like any other edge`() =
        runTest {
            val filter = """<filter id="f" filterUnits="userSpaceOnUse" x="-300" y="-300" width="400" height="800">
                <feGaussianBlur stdDeviation="10"/></filter>"""
            onBothCanvases(
                """$filter<rect x="-600" y="-300" width="1200" height="800" filter="url(#f)"/>""",
            ) { name, picture ->
                assertEquals(EDGE_COVERAGE[1], picture.coverage(SIDE / 2 - 1), 0.04, name)
                assertEquals(EDGE_COVERAGE[0], picture.coverage(SIDE / 2 - 10), 0.04, name)
                assertEquals(0.0, picture.coverage(SIDE / 2), name)
            }
        }

    @Test
    fun `a shadow is blurred before it moves half out of the filter region`() =
        runTest {
            val filter = """<filter id="f" filterUnits="userSpaceOnUse" x="-600" y="-300" width="700" height="800">
                <feDropShadow dx="300" dy="0" stdDeviation="10" flood-color="#000"/></filter>"""
            onBothCanvases(
                """$filter<rect x="-210" y="-300" width="20" height="800" filter="url(#f)"/>""",
            ) { name, picture ->
                // The middle of a bar two sigmas wide.
                assertEquals(0.683, picture.coverage(SIDE / 2 - 1), 0.04, name)
            }
        }

    @Test
    fun `a shadow of what touches the filter region is soft on that side too`() =
        runTest {
            val filter = """<filter id="f" filterUnits="userSpaceOnUse" x="-200" y="-300" width="700" height="800">
                <feDropShadow dx="300" dy="0" stdDeviation="10" flood-color="#000"/></filter>"""
            onBothCanvases(
                """$filter<rect x="-600" y="-300" width="500" height="800" filter="url(#f)"/>""",
            ) { name, picture ->
                assertEquals(EDGE_COVERAGE[1], picture.coverage(SIDE / 2), 0.04, name)
                assertEquals(EDGE_COVERAGE[2], picture.coverage(SIDE / 2 - 10), 0.04, name)
            }
        }

    @Test
    fun `a shadow without a blur has a hard edge`() =
        runTest {
            val filter = """<feDropShadow dx="300" dy="0" stdDeviation="0" flood-color="#000"/>"""
            onBothCanvases(
                """${filter(filter)}<rect x="-500" y="-300" width="300" height="800" filter="url(#f)"/>""",
            ) { name, picture ->
                assertEquals(1.0, picture.coverage(SIDE / 2 - 1), 0.01, name)
                assertEquals(0.0, picture.coverage(SIDE / 2), 0.01, name)
            }
        }

    @Test
    fun `a primitive that Android leaves out does not cut the element`() =
        runTest {
            val filter = """<feOffset dx="100" x="100" y="0" width="100" height="200"/>"""
            onBothCanvases(
                """${filter(filter)}<rect x="10" y="70" width="60" height="60" filter="url(#f)"/>""",
            ) { name, picture ->
                assertEquals(listOf(0.0, 1.0, 1.0, 0.0), listOf(9, 10, 69, 70).map { picture.coverage(it) }, name)
            }
        }

    @Test
    fun `SourceAlpha is the element in black`() =
        runTest {
            val rect = """<rect x="-300" y="-300" width="400" height="800" fill="#f00" filter="url(#f)"/>"""
            val primitives =
                listOf(
                    """<feGaussianBlur in="SourceAlpha" stdDeviation="10"/>""",
                    """<feGaussianBlur in="SourceAlpha" stdDeviation="0"/>""",
                    """<feGaussianBlur in="SourceAlpha" stdDeviation="0"/><feGaussianBlur stdDeviation="10"/>""",
                    """<feDropShadow in="SourceAlpha" dx="-9" flood-color="#000"/>""",
                    """<feColorMatrix in="SourceAlpha" type="saturate" values="1"/>""",
                )
            for (primitive in primitives) {
                onBothCanvases("${filter(primitive)}$rect") { name, picture ->
                    assertEquals(AndroidColor.BLACK, picture.getPixel(SIDE / 4, SIDE / 2), "$name, $primitive")
                }
            }
        }

    @Test
    fun `a colour matrix acts before the opacity`() =
        runTest {
            val filter = """<feColorMatrix type="matrix" values="0 0 0 0 1  0 0 0 0 0  0 0 0 0 0  0 0 0 2 0"/>"""
            onBothCanvases(
                """${filter(filter)}<rect width="$SIDE" height="$SIDE" opacity=".5" filter="url(#f)"/>""",
            ) { name, picture ->
                val pixel = picture.getPixel(SIDE / 2, SIDE / 2)
                assertEquals(LEVELS, AndroidColor.red(pixel), name)
                assertEquals(LEVELS / 2.0, AndroidColor.alpha(pixel).toDouble(), 2.0, name)
            }
        }

    @Test
    fun `a mask far larger than the canvas is as sharp as a small one`() =
        runTest {
            for (zoom in listOf(1, 3)) {
                val mask = """<mask id="m" maskUnits="userSpaceOnUse" $LARGE_REGION><rect width="100" height="800" fill="#fff"/></mask>"""
                val shape = """<g mask="url(#m)"><rect x="-300" y="-300" width="900" height="900"/></g>"""
                onBothCanvases(
                    """$mask<g transform="scale($zoom) translate(${100 / zoom - 100} 0)">$shape</g>""",
                ) { name, picture ->
                    assertEquals(1.0, picture.coverage(100 / zoom * zoom - 2), "$name, inside at zoom $zoom")
                    assertEquals(0.0, picture.coverage(100 / zoom * zoom + 1), "$name, outside at zoom $zoom")
                }
            }
        }

    @Test
    fun `a blur in a region far larger than the canvas spreads by its standard deviation`() =
        runTest {
            val filter = """<filter id="f" filterUnits="userSpaceOnUse" $LARGE_REGION><feGaussianBlur stdDeviation="10"/></filter>"""
            onBothCanvases(
                """$filter<rect x="-300" y="-300" width="400" height="800" filter="url(#f)"/>""",
            ) { name, picture ->
                assertEdge(name, picture, sigma = 10)
            }
        }

    @Test
    fun `a shadow from outside the canvas falls in a region far larger than it`() =
        runTest {
            val filter =
                """<filter id="f" filterUnits="userSpaceOnUse" $LARGE_REGION>
                <feDropShadow dx="300" dy="0" stdDeviation="10" flood-color="#000"/></filter>"""
            onBothCanvases(
                """$filter<rect x="-500" y="-300" width="300" height="800" filter="url(#f)"/>""",
            ) { name, picture ->
                assertEdge(name, picture, sigma = 10)
            }
        }

    @Test
    fun `a pattern tile far larger than the canvas is sharp`() =
        runTest {
            val tile = """<rect x="50" width="50" height="50000" fill="#f00"/>"""
            val pattern = """<pattern id="p" width="50000" height="50000" patternUnits="userSpaceOnUse">$tile</pattern>"""
            onBothCanvases("""$pattern<rect width="50000" height="50000" fill="url(#p)"/>""") { name, picture ->
                assertEquals(listOf(0.0, 1.0, 1.0, 0.0), listOf(48, 51, 98, 101).map { picture.coverage(it) }, name)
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
    val coverages = listOf(-sigma, 0, sigma).map { picture.coverage(SIDE / 2 + it) }
    EDGE_COVERAGE.zip(coverages).forEach { edge ->
        // A pixel is half a unit away from the place that is asked for.
        assertEquals(edge.first, edge.second, 0.02 + 0.2 / sigma, "$name: $coverages")
    }
}

/** The alpha at [x] in the middle row, from 0 to 1. */
private fun Bitmap.coverage(x: Int): Double = AndroidColor.alpha(getPixel(x, SIDE / 2)) / LEVELS.toDouble()

private suspend fun onBothCanvases(
    content: String,
    check: (String, Bitmap) -> Unit,
) {
    val doc =
        VektorParser
            .parse(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $SIDE $SIDE">$content</svg>""",
            ).doc
    check(
        "software",
        VektorRasterizer
            .rasterize(doc, PixelSize(SIDE, SIDE))
            .bitmap
            .toComposeBitmap()
            .asAndroidBitmap(),
    )
    val prepared = VektorRasterizer.prepareSvgUnloaded(doc)
    val picture =
        hardwarePicture { canvas ->
            CanvasDrawScope().draw(
                Density(1f),
                LayoutDirection.Ltr,
                Canvas(canvas),
                Size(SIDE.toFloat(), SIDE.toFloat()),
            ) {
                prepared.draw(this, Affine.identity(), testTextMeasurer())
            }
        }
    check("hardware", picture)
}
