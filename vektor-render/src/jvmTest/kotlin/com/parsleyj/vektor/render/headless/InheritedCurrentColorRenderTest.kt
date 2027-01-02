package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import com.parsleyj.vektor.render.headless.RenderTestSupport.differingPixels
import com.parsleyj.vektor.render.headless.RenderTestSupport.pixelsOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pixel evidence for an inherited `currentColor`: the keyword travels down the tree and resolves
 * on the element that paints, with that element's own `color`, not with the color of the element
 * where the paint was written (CSS Color 4, as Chrome draws it).
 *
 * Each case compares the `currentColor` form with the equivalent form that writes the expected
 * color outright, so no font metric or geometry constant is pinned.
 */
class InheritedCurrentColorRenderTest {
    /** @covers SVG11.12.2.01 */
    @Test
    fun `an inherited currentColor fill paints with the color of the element that paints`() {
        val inherited =
            """<g fill="currentColor" color="#ff0000"><rect width="50" height="50" color="#0000ff"/></g>"""
        val explicit =
            """<g fill="#0000ff" color="#ff0000"><rect width="50" height="50" color="#0000ff"/></g>"""
        assertEquals(expected = 0, actual = differingPixels(first = explicit, second = inherited))
        assertEquals(expected = Color.Blue, actual = pixelsOf(content = inherited)[25, 25])
    }

    /** @covers SVG11.12.2.01 */
    @Test
    fun `an inherited currentColor fill on a text paints with the color of the run that paints`() {
        val inherited =
            """<text fill="currentColor" color="#ff0000" y="40" x="55" font-size="40"><tspan color="#0000ff">A</tspan></text>"""
        val explicit =
            """<text fill="#0000ff" color="#ff0000" y="40" x="55" font-size="40"><tspan color="#0000ff">A</tspan></text>"""
        assertEquals(expected = 0, actual = differingPixels(first = explicit, second = inherited))
    }

    /** @covers SVG11.12.2.01 */
    @Test
    fun `an inherited currentColor stroke paints with the color of the element that paints`() {
        val inherited =
            """<g stroke="currentColor" color="#ff0000" fill="none">""" +
                """<rect x="10" y="10" width="30" height="30" color="#0000ff" stroke-width="8"/></g>"""
        val explicit =
            """<g stroke="#0000ff" color="#ff0000" fill="none">""" +
                """<rect x="10" y="10" width="30" height="30" color="#0000ff" stroke-width="8"/></g>"""
        assertEquals(expected = 0, actual = differingPixels(first = explicit, second = inherited))
    }

    @Test
    fun `the nearest ancestor color wins for an inherited currentColor`() {
        val inherited =
            """<g fill="currentColor" color="#ff0000"><g color="#008000"><rect width="50" height="50"/></g></g>"""
        val explicit =
            """<g fill="#008000" color="#ff0000"><g color="#008000"><rect width="50" height="50"/></g></g>"""
        assertEquals(expected = 0, actual = differingPixels(first = explicit, second = inherited))
    }

    @Test
    fun `two siblings paint an inherited currentColor each with its own color`() {
        val drawn =
            pixelsOf(
                content =
                    """<g fill="currentColor" color="#ff0000">""" +
                        """<rect width="25" height="50"/><rect x="25" width="25" height="50" color="#0000ff"/></g>""",
            )
        assertEquals(expected = Color.Red, actual = drawn[12, 25])
        assertEquals(expected = Color.Blue, actual = drawn[37, 25])
    }

    @Test
    fun `a context-fill carries the keyword and resolves where the marker content stands`() {
        val marker =
            """<defs><marker id="m" markerWidth="20" markerHeight="20" refX="10" refY="10" """ +
                """markerUnits="userSpaceOnUse" color="#ff0000"><rect width="20" height="20" fill="context-fill"/>""" +
                """</marker></defs>"""
        val shape =
            """<path d="M10 25 H90" stroke="none" fill="currentColor" color="#0000ff" marker-end="url(#m)"/>"""
        val explicit = marker.replace(oldValue = "context-fill", newValue = "#ff0000") + shape
        assertEquals(expected = 0, actual = differingPixels(first = explicit, second = marker + shape))
    }
}
