package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.render.toRasterPixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.set
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An edit of the root's viewBox moves the origin in percent of what an `<feImage>` or a `<textPath>` names. */
class EditedViewportOfTargetTest {
    @Test
    fun `the target of an image filter used inside a nested svg`() =
        assertEditDrawsAsNewFile(
            """
            <defs><g id="t"><rect x="40" y="40" width="30" height="10" transform="rotate(45)" transform-origin="50% 50%"/></g></defs>
            <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="100" height="100"><feImage href="#t"/></filter>
            <svg width="100" height="100" viewBox="0 0 100 100"><rect width="100" height="100" filter="url(#f)"/></svg>
            """,
        )

    @Test
    fun `the path of a text inside a nested svg`() =
        assertEditDrawsAsNewFile(
            """
            <defs><path id="p" d="M10 50H90" transform="rotate(45)" transform-origin="50% 50%"/></defs>
            <svg width="100" height="100" viewBox="0 0 100 100"><text font-size="20"><textPath href="#p">HHHH</textPath></text></svg>
            """,
        )

    private fun assertEditDrawsAsNewFile(content: String) =
        runTest {
            val old = VektorParser.parse(svg("0 0 100 100", content)).doc
            val before = pixels(old)
            val edited = pixels(old.set(old.root.nodeId, SvgSvg.ViewBox, Rect(0f, 0f, 120f, 120f)))
            val fresh = pixels(VektorParser.parse(svg("0 0 120 120", content)).doc)
            assertTrue(before.any { it != before[0] }, "something is drawn")
            assertEquals(0, fresh.indices.count { fresh[it] != edited[it] }, "pixels that differ from the edited file")
        }

    private suspend fun pixels(doc: SvgDocument): List<Int> {
        val map = VektorRasterizer.rasterize(doc, PixelSize(120, 120)).bitmap.toRasterPixelMap()
        return map.buffer.toList()
    }

    private fun svg(
        viewBox: String,
        content: String,
    ): String = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="$viewBox">$content</svg>"""
}
