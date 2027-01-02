package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The outermost `<svg>` is a box of the page, so its `transform-origin` starts at the corner of that box, where
 * the `viewBox` starts. For the elements inside it starts at the point 0,0. Chrome draws both like this.
 */
class RootOriginTest {
    @Test
    fun `the root turns around a point that starts at the corner of its viewBox`() =
        runTest {
            for (origin in listOf("50% 50%", "center", "100px 100px")) {
                val svg =
                    svg(
                        rootAttributes = """transform="rotate(90)" transform-origin="$origin"""",
                        content = """<rect x="200" y="20" width="20" height="20"/>""",
                    )
                assertSquareAt(svg = svg, x = 170, y = 110, message = origin)
                assertSquareAt(
                    svg = writeSvg(doc = VektorParser.parse(xml = svg).doc).svg,
                    x = 170,
                    y = 110,
                    message = "$origin, written and read again",
                )
            }
        }

    @Test
    fun `the root turns around the middle of its box when it names no point`() =
        runTest {
            for (attributes in listOf("""transform="rotate(90)"""", """style="transform: rotate(90deg)"""")) {
                val svg =
                    svg(rootAttributes = attributes, content = """<rect x="200" y="20" width="20" height="20"/>""")
                assertSquareAt(svg = svg, x = 170, y = 110, message = attributes)
                assertSquareAt(
                    svg = writeSvg(doc = VektorParser.parse(xml = svg).doc).svg,
                    x = 170,
                    y = 110,
                    message = "$attributes, written and read again",
                )
            }
        }

    @Test
    fun `a transform set on the root is written as it draws`() =
        runTest {
            val document =
                VektorParser
                    .parse(
                        xml = svg(rootAttributes = "", content = """<rect x="200" y="20" width="20" height="20"/>"""),
                    ).doc
            val smaller =
                document.set(
                    id = document.root.nodeId,
                    attr = Attributes.Transform,
                    value = Affine.scale(sx = 0.5f, sy = 0.5f),
                )
            assertSquareAt(document = smaller, x = 5, y = 15, message = "from the point 0,0")
            assertSquareAt(svg = writeSvg(doc = smaller).svg, x = 5, y = 15, message = "written and read again")
        }

    @Test
    fun `an element inside turns around a point that starts at zero`() =
        runTest {
            val rect = """<rect x="150" y="20" width="20" height="20" transform="rotate(90)" transform-origin="50% 50%"/>"""
            assertSquareAt(svg = svg(rootAttributes = "", content = rect), x = 70, y = 160, message = "inside")
        }

    private suspend fun assertSquareAt(
        svg: String,
        x: Int,
        y: Int,
        message: String,
    ) = assertSquareAt(document = VektorParser.parse(xml = svg).doc, x = x, y = y, message = message)

    private suspend fun assertSquareAt(
        document: SvgDocument,
        x: Int,
        y: Int,
        message: String,
    ) {
        awaitSkiaRuntime()
        val pixels =
            VektorRasterizer
                .rasterize(document = document, size = PixelSize(width = 200, height = 200))
                .bitmap
                .toRasterPixelMap()
        assertEquals(expected = 1f, actual = pixels[x, y].alpha, message = message)
    }

    private fun svg(
        rootAttributes: String,
        content: String,
    ): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="100 0 200 200" $rootAttributes>$content</svg>"""
}
