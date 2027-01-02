package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.set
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
                val svg = svg("""transform="rotate(90)" transform-origin="$origin"""", """<rect x="200" y="20" width="20" height="20"/>""")
                assertSquareAt(svg, x = 170, y = 110, origin)
                assertSquareAt(writeSvg(VektorParser.parse(svg).doc).svg, x = 170, y = 110, "$origin, written and read again")
            }
        }

    @Test
    fun `the root turns around the middle of its box when it names no point`() =
        runTest {
            for (attributes in listOf("""transform="rotate(90)"""", """style="transform: rotate(90deg)"""")) {
                val svg = svg(attributes, """<rect x="200" y="20" width="20" height="20"/>""")
                assertSquareAt(svg, x = 170, y = 110, attributes)
                assertSquareAt(writeSvg(VektorParser.parse(svg).doc).svg, x = 170, y = 110, "$attributes, written and read again")
            }
        }

    @Test
    fun `a transform set on the root is written as it draws`() =
        runTest {
            val document = VektorParser.parse(svg("", """<rect x="200" y="20" width="20" height="20"/>""")).doc
            val smaller = document.set(document.root.nodeId, Attributes.Transform, Affine.scale(0.5f, 0.5f))
            assertSquareAt(smaller, x = 5, y = 15, "from the point 0,0")
            assertSquareAt(writeSvg(smaller).svg, x = 5, y = 15, "written and read again")
        }

    @Test
    fun `an element inside turns around a point that starts at zero`() =
        runTest {
            val rect = """<rect x="150" y="20" width="20" height="20" transform="rotate(90)" transform-origin="50% 50%"/>"""
            assertSquareAt(svg("", rect), x = 70, y = 160, "inside")
        }

    private suspend fun assertSquareAt(
        svg: String,
        x: Int,
        y: Int,
        message: String,
    ) = assertSquareAt(VektorParser.parse(svg).doc, x, y, message)

    private suspend fun assertSquareAt(
        document: SvgDocument,
        x: Int,
        y: Int,
        message: String,
    ) {
        awaitSkiaRuntime()
        val pixels =
            VektorRasterizer
                .rasterize(document, PixelSize(200, 200))
                .bitmap.toRasterPixelMap()
        assertEquals(1f, pixels[x, y].alpha, message)
    }

    private fun svg(
        rootAttributes: String,
        content: String,
    ): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="100 0 200 200" $rootAttributes>$content</svg>"""
}
