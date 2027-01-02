package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.page
import com.parsleyj.vektor.raster.headless.RenderTestSupport.assertChannelClose
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/**
 * Single-page rendering of a multi-page template (ADR-0028): the
 * page's viewport and viewBox become the canvas, other pages do not paint,
 * a gradient defined outside the page still resolves, and inherited
 * properties of the page's ancestors still apply.
 */
class SvgPageRenderTest {
    // Both pages sit at the origin and "front" paints after "back", so a
    // render of "back" that still painted "front" would come out green.
    private val doc =
        parseDoc(
            svg = """<svg viewBox="0 0 64 64">
                <defs><linearGradient id="blue"><stop offset="0" stop-color="#0000ff"/></linearGradient></defs>
                <svg data-page="back" id="page-back" width="32" height="32" viewBox="0 0 4 4">
                    <rect width="2" height="4" fill="#ff0000"/>
                    <rect x="2" width="2" height="4" fill="url(#blue)"/>
                </svg>
                <svg data-page="front" width="32" height="32"><rect width="32" height="32" fill="#00ff00"/></svg>
            </svg>""",
        )

    @Test
    fun `page looked up by id renders its own viewBox on its own canvas`() {
        val px =
            RenderTestSupport.rasterizeToPixels(
                doc = doc.page(key = "page-back"),
                size = IntSize(width = 32, height = 32),
            )
        assertRgb(expected = Color.Red, actual = px[4, 16])
        assertRgb(expected = Color.Blue, actual = px[28, 16])
    }

    @Test
    fun `page by index renders only that page even where another page overlaps`() {
        val px = RenderTestSupport.rasterizeToPixels(doc = doc.page(index = 0), size = IntSize(width = 32, height = 32))
        assertRgb(expected = Color.Red, actual = px[4, 16])
        assertRgb(expected = Color.Blue, actual = px[28, 16])
    }

    @Test
    fun `fill inherited from an ancestor group applies to the page`() {
        val themed =
            parseDoc(
                svg = """<svg viewBox="0 0 10 10"><g fill="#ff0000" opacity="0">
                    <svg data-page="a" width="10" height="10"><rect width="10" height="10"/></svg>
                </g></svg>""",
            )
        assertRgb(
            expected = Color.Red,
            actual =
                RenderTestSupport.rasterizeToPixels(
                    doc = themed.page(key = "a"),
                    size = IntSize(width = 10, height = 10),
                )[5, 5],
        )
    }

    @Test
    fun `fill from a CSS class on an ancestor applies to the page`() {
        val themed =
            parseDoc(
                svg = """<svg viewBox="0 0 10 10"><style>.theme { fill: #0000ff }</style><g class="theme">
                    <svg data-page="a" width="10" height="10"><rect width="10" height="10"/></svg>
                </g></svg>""",
            )
        assertRgb(
            expected = Color.Blue,
            actual =
                RenderTestSupport.rasterizeToPixels(
                    doc = themed.page(key = "a"),
                    size = IntSize(width = 10, height = 10),
                )[5, 5],
        )
    }

    @Test
    fun `root inherited fill is kept and root opacity is dropped`() {
        val themed =
            parseDoc(
                svg = """<svg viewBox="0 0 10 10" fill="#ff0000" opacity="0">
                    <svg data-page="a" width="10" height="10"><rect width="10" height="10"/></svg>
                </svg>""",
            )
        assertRgb(
            expected = Color.Red,
            actual =
                RenderTestSupport.rasterizeToPixels(
                    doc = themed.page(key = "a"),
                    size = IntSize(width = 10, height = 10),
                )[5, 5],
        )
    }

    @Test
    fun `nested svg appended from another document clips by its own rect`() {
        val a =
            parseDoc(
                svg = """<svg viewBox="0 0 40 40"><svg width="10" height="10"><rect width="40" height="40" fill="#ff0000"/></svg></svg>""",
            )
        val b =
            parseDoc(
                svg = """<svg viewBox="0 0 40 40"><svg width="20" height="20"><rect width="40" height="40" fill="#0000ff"/></svg></svg>""",
            )
        val merged = a.append(parentId = a.root.nodeId, child = b.root.children.single())
        val px = RenderTestSupport.rasterizeToPixels(doc = merged, size = IntSize(width = 40, height = 40))
        assertRgb(expected = Color.Blue, actual = px[15, 15])
        assertRgb(expected = Color.White, actual = px[30, 30])
    }
}

private fun parseDoc(svg: String): SvgDocument = runBlocking { VektorParser.parse(xml = svg).doc }

private fun assertRgb(
    expected: Color,
    actual: Color,
) {
    assertChannelClose(expected = expected.red, actual = actual.red)
    assertChannelClose(expected = expected.green, actual = actual.green)
    assertChannelClose(expected = expected.blue, actual = actual.blue)
}
