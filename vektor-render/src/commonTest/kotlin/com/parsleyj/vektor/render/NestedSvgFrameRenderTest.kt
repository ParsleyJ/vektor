package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.set
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NestedSvgFrameRenderTest {
    @Test
    fun `edited viewport changes scaling and clipping and responds to overflow`() =
        runTest {
            awaitSkiaRuntime()
            val doc =
                VektorParser
                    .parse(
                        """<svg viewBox="0 0 400 300"><svg id="frame" width="100" height="50" viewBox="0 0 20 10">
                       <rect width="30" height="10" fill="red"/></svg></svg>""",
                    ).doc
            val node = assertIs<SvgG>(doc.getElementById("frame"))
            val frame = node.viewport.let(::assertNotNull).copy(size = Size(300f, 200f))
            for (overflow in listOf(Overflow.HIDDEN, Overflow.VISIBLE, Overflow.HIDDEN)) {
                val edited =
                    doc
                        .set(node.nodeId, SvgG.Viewport, frame)
                        .set(node.nodeId, Attributes.Style, node.style.copy(overflow = overflow))
                val pixels = VektorRasterizer.rasterize(edited, IntSize(400, 300)).bitmap.toPixelMap()
                assertTrue(pixels[250, 50].alpha > 0.9f)
                val expectedAlpha =
                    if (overflow == Overflow.VISIBLE) {
                        1f
                    } else {
                        0f
                    }
                assertEquals(expectedAlpha, pixels[320, 50].alpha)
            }
        }

    @Test
    fun `edited viewport survives write and read with scaling and clipping`() =
        runTest {
            awaitSkiaRuntime()
            val doc =
                VektorParser
                    .parse(
                        """<svg viewBox="0 0 400 300"><svg id="frame" width="100" height="50" viewBox="0 0 20 10">
                       <rect width="30" height="10" fill="red"/></svg></svg>""",
                    ).doc
            val node = assertIs<SvgG>(doc.getElementById("frame"))
            val frame = node.viewport.let(::assertNotNull).copy(size = Size(300f, 200f))
            val edited = doc.set(node.nodeId, SvgG.Viewport, frame)
            val written = writeSvg(edited)
            assertTrue(written.issues.isEmpty(), written.issues.toString())
            val reparsed = VektorParser.parse(written.svg).doc
            val pixels = VektorRasterizer.rasterize(reparsed, IntSize(400, 300)).bitmap.toPixelMap()
            assertTrue(pixels[250, 50].alpha > 0.9f)
            assertEquals(0f, pixels[320, 50].alpha)
        }

    @Test
    fun `nested svg in pattern clips without synthetic id warning`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    """<svg viewBox="0 0 100 100"><defs><pattern id="p" patternUnits="userSpaceOnUse" width="100" height="100">
                        <svg width="20" height="20"><rect width="80" height="80" fill="red"/></svg>
                        </pattern></defs><rect width="100" height="100" fill="url(#p)"/></svg>""",
                    IntSize(100, 100),
                )
            val pixels = result.bitmap.toPixelMap()
            assertTrue(pixels[10, 10].alpha > 0.9f)
            assertEquals(0f, pixels[30, 10].alpha)
            assertTrue(result.issues.none { "__vektor-nested-svg" in it.message }, result.issues.toString())
        }

    /** @covers SVG11.5.6.03 */
    @Test
    fun `use width and height replace nested svg viewport`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    """<svg viewBox="0 0 100 100"><defs><svg id="s" width="50" height="50" viewBox="0 0 10 10">
                        <rect width="10" height="10" fill="red"/></svg></defs><use href="#s" width="80" height="80"/></svg>""",
                    IntSize(100, 100),
                )
            val pixels = result.bitmap.toPixelMap()
            assertTrue(pixels[70, 40].alpha > 0.9f)
            assertEquals(0f, pixels[85, 40].alpha)
        }

    /** @covers SVG11.5.6.03 */
    @Test
    fun `use width and height do not resize a non viewport target`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    """<svg viewBox="0 0 100 100"><defs><rect id="s" width="50" height="50" fill="red"/></defs>
                       <use href="#s" width="80" height="80"/></svg>""",
                    IntSize(100, 100),
                )
            val pixels = result.bitmap.toPixelMap()
            assertTrue(pixels[40, 40].alpha > 0.9f)
            assertEquals(0f, pixels[70, 40].alpha)
        }

    /** Chrome paints the offset rectangle at x=120..139 for a nested viewport at x=100 with a 2x fit. */
    @Test
    fun `nested svg filter uses viewBox coordinate space`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    """<svg viewBox="0 0 300 140"><defs>
                        <filter id="f" filterUnits="userSpaceOnUse" primitiveUnits="userSpaceOnUse" x="-100" y="-100" width="250" height="250">
                        <feOffset dx="10" dy="0"/></filter></defs>
                        <svg x="100" y="20" width="100" height="100" viewBox="0 0 50 50" filter="url(#f)">
                        <rect width="10" height="10" fill="red"/></svg></svg>""",
                    IntSize(300, 140),
                )
            val pixels = result.bitmap.toPixelMap()
            assertEquals(0f, pixels[115, 25].alpha)
            assertTrue(pixels[125, 25].alpha > 0.9f)
            assertEquals(0f, pixels[145, 25].alpha)
        }
}
