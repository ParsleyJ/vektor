package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.document.set
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An edit of the root's viewBox moves the origin in percent of what an `<feImage>` or a `<textPath>` names. */
class EditedViewportOfTargetTest {
    @Test
    fun `the target of an image filter used inside a nested svg`() =
        assertEditDrawsAsNewFile(
            content = """
            <defs><g id="t"><rect x="40" y="40" width="30" height="10" transform="rotate(45)" transform-origin="50% 50%"/></g></defs>
            <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="100" height="100"><feImage href="#t"/></filter>
            <svg width="100" height="100" viewBox="0 0 100 100"><rect width="100" height="100" filter="url(#f)"/></svg>
            """,
        )

    @Test
    fun `the path of a text inside a nested svg`() =
        assertEditDrawsAsNewFile(
            content = """
            <defs><path id="p" d="M10 50H90" transform="rotate(45)" transform-origin="50% 50%"/></defs>
            <svg width="100" height="100" viewBox="0 0 100 100"><text font-size="20"><textPath href="#p">HHHH</textPath></text></svg>
            """,
        )

    private fun assertEditDrawsAsNewFile(content: String) =
        runTest {
            val old = VektorParser.parse(xml = svg(viewBox = "0 0 100 100", content = content)).doc
            val before = pixels(doc = old)
            val edited =
                pixels(
                    doc =
                        old.set(
                            id = old.root.nodeId,
                            attr = SvgSvg.ViewBox,
                            value = Rect(x = 0f, y = 0f, width = 120f, height = 120f),
                        ),
                )
            val fresh = pixels(doc = VektorParser.parse(xml = svg(viewBox = "0 0 120 120", content = content)).doc)
            assertTrue(actual = before.any { it != before[0] }, message = "something is drawn")
            assertEquals(
                expected = 0,
                actual =
                    fresh.indices.count {
                        fresh[it] != edited[it]
                    },
                message = "pixels that differ from the edited file",
            )
        }

    private suspend fun pixels(doc: SvgDocument): List<Int> {
        val map =
            VektorRasterizer
                .rasterize(
                    document = doc,
                    size = PixelSize(width = 120, height = 120),
                ).bitmap
                .toRasterPixelMap()
        return map.buffer.toList()
    }

    private fun svg(
        viewBox: String,
        content: String,
    ): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="$viewBox">$content</svg>"""
}
