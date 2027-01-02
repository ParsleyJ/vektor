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
import kotlin.test.assertTrue

/** What a pattern tile may hold besides plain shapes. The tile is 60 units wide and drawn twice, side by side. */
class PatternTileContentTest {
    @Test
    fun textInATileIsDrawnInEveryRepeat() =
        runTest {
            val pixels = render(tile = """<text x="5" y="50" font-size="60">A</text>""")
            val first = inkColumns(pixels = pixels, from = 0)
            assertTrue(actual = first.isNotEmpty(), message = "the tile draws its text")
            assertEquals(
                expected = first,
                actual = inkColumns(pixels = pixels, from = TILE),
                message = "ink columns of the second repeat",
            )
        }

    @Test
    fun aClipPathOnATileChildCutsIt() =
        runTest {
            val pixels =
                render(
                    definitions = """<clipPath id="c"><rect width="20" height="20"/></clipPath>""",
                    tile = red(attribute = """clip-path="url(#c)""""),
                )
            assertCut(pixels = pixels)
        }

    @Test
    fun aMaskOnATileChildCutsIt() =
        runTest {
            val pixels =
                render(
                    definitions = """<mask id="c"><rect width="20" height="20" fill="#fff"/></mask>""",
                    tile = red(attribute = """mask="url(#c)""""),
                )
            assertCut(pixels = pixels)
        }

    @Test
    fun aFilterOnATileChildApplies() =
        runTest {
            val pixels =
                render(
                    definitions = """<filter id="c"><feFlood flood-color="#00f"/></filter>""",
                    tile = red(attribute = """filter="url(#c)""""),
                )
            assertEquals(expected = Color.Blue, actual = pixels[10, 10])
            assertEquals(expected = Color.Blue, actual = pixels[TILE + 40, 40])
        }

    @Test
    fun aTileChildInheritsFromTheGroupsAroundIt() =
        runTest {
            val pixels = render(tile = """<g fill="#f00"><rect width="60" height="60"/></g>""")
            assertEquals(expected = Color.Red, actual = pixels[10, 10])
        }

    @Test
    fun aTileChildInheritsFromTheElementsAroundThePattern() =
        runTest {
            val pattern =
                """<pattern id="p" width="60" height="60" patternUnits="userSpaceOnUse">
                <rect width="60" height="30"/><rect y="30" width="60" height="30" fill="currentColor"/></pattern>"""
            val user = """<g fill="#f00" color="#f00"><rect width="120" height="60" fill="url(#p)"/></g>"""
            val pixels = draw(content = """<g fill="#00f" color="#0f0">$pattern</g>$user""")
            assertEquals(expected = Color.Blue, actual = pixels[10, 10])
            assertEquals(expected = Color.Green, actual = pixels[10, 40])
        }

    @Test
    fun aPatternInAReusedGroupKeepsItsOwnColourForOthers() =
        runTest {
            val tile = """<rect width="60" height="60"/>"""
            val pattern = """<pattern id="p" width="60" height="60" patternUnits="userSpaceOnUse">$tile</pattern>"""
            val reuse = """<use href="#s" fill="#f00"/><symbol id="s">$pattern</symbol>"""
            assertEquals(
                expected = Color.Black,
                actual = draw(content = """$reuse<rect width="120" height="60" fill="url(#p)"/>""")[10, 10],
            )
        }
}

private const val TILE = 60

private fun red(attribute: String): String = """<rect width="60" height="60" fill="#f00" $attribute/>"""

/** Red in the first 20 units of each repeat, nothing beyond. */
private fun assertCut(pixels: PixelMap) {
    for (repeat in listOf(0, TILE)) {
        assertEquals(expected = Color.Red, actual = pixels[repeat + 10, 10])
        assertEquals(expected = Color.Transparent, actual = pixels[repeat + 40, 40])
    }
}

/** The columns of the repeat that starts at [from] with a pixel in them, counted from its left edge. */
private fun inkColumns(
    pixels: PixelMap,
    from: Int,
): List<Int> = (0 until TILE).filter { x -> (0 until TILE).any { y -> pixels[from + x, y].alpha > 0f } }

private suspend fun render(
    definitions: String = "",
    tile: String,
): PixelMap =
    draw(
        content = """$definitions
        <pattern id="p" width="$TILE" height="$TILE" patternUnits="userSpaceOnUse">$tile</pattern>
        <rect width="120" height="60" fill="url(#p)"/>""",
    )

private suspend fun draw(content: String): PixelMap {
    awaitSkiaRuntime()
    val doc = VektorParser.parse(xml = """<svg viewBox="0 0 120 60">$content</svg>""").doc
    val tree = VektorRasterizer.prepareSvgUnloaded(document = doc).canvasTree(fit = Affine.identity())
    val bitmap = ImageBitmap(width = 2 * TILE, height = TILE)
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = Canvas(image = bitmap),
        size =
            Size(
                width =
                    2f * TILE,
                height = TILE.toFloat(),
            ),
    ) {
        drawTree(scope = this, tree = tree, textMeasurer = testTextMeasurer())
    }
    return bitmap.toPixelMap()
}
