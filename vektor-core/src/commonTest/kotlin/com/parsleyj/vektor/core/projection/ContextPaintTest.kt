package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.internal.domain.svgG
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.core.projection.internal.domain.foldUseLayer
import com.parsleyj.vektor.core.projection.internal.domain.substituteContextPaint
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Unit contracts for the SVG 2 context-paint substitution:
 * [substituteContextPaint]'s tree rewrite and [foldUseLayer]'s
 * use-boundary resolution.
 */
class ContextPaintTest {
    private val red = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
    private val blue = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f))

    @Test
    fun `context sentinels substitute with the supplied paints throughout the subtree`() {
        val tree =
            svgG(
                nodeId = NodeId.mint(),
                children =
                    persistentListOf(
                        rect(style = Style(fill = Paint.ContextFill, stroke = Paint.ContextStroke)),
                    ),
            )
        val substituted =
            assertIs<SvgG>(value = substituteContextPaint(node = tree, contextFill = red, contextStroke = blue))
        val leaf = assertIs<SvgRect>(value = substituted.children.single())
        assertEquals(
            expected = red,
            actual = leaf.style.fill,
            message = "context-fill must substitute with the context element's fill",
        )
        assertEquals(
            expected = blue,
            actual = leaf.style.stroke,
            message = "context-stroke must substitute with the context element's stroke",
        )
    }

    @Test
    fun `null replacements lower the sentinels to plain inheritance`() {
        val leaf = rect(style = Style(fill = Paint.ContextFill, stroke = Paint.ContextStroke))
        val substituted =
            assertIs<SvgRect>(value = substituteContextPaint(node = leaf, contextFill = null, contextStroke = null))
        assertNull(actual = substituted.style.fill, message = "an unset context fill lowers to inherit")
        assertNull(actual = substituted.style.stroke, message = "an unset context stroke lowers to inherit")
    }

    @Test
    fun `non-sentinel paints pass through untouched with reference identity`() {
        val leaf = rect(style = Style(fill = red, stroke = Paint.None))
        val substituted = substituteContextPaint(node = leaf, contextFill = blue, contextStroke = blue)
        assertEquals(
            expected = leaf,
            actual = substituted,
            message = "a subtree without sentinels must be value-identical",
        )
    }

    @Test
    fun `foldUseLayer resolves context sentinels against the use layer`() {
        val own = Style(fill = Paint.ContextFill, stroke = Paint.ContextStroke)
        val use = Style(fill = red, stroke = blue)
        val folded = own.foldUseLayer(use = use)
        assertEquals(
            expected = red,
            actual = folded.fill,
            message = "context-fill on the target must take the use's fill",
        )
        assertEquals(
            expected = blue,
            actual = folded.stroke,
            message = "context-stroke on the target must take the use's stroke",
        )
    }

    @Test
    fun `foldUseLayer crosses fill and stroke when the sentinel asks for the other paint`() {
        val own = Style(fill = Paint.ContextStroke, stroke = Paint.ContextFill)
        val use = Style(fill = red, stroke = blue)
        val folded = own.foldUseLayer(use = use)
        assertEquals(expected = blue, actual = folded.fill, message = "fill=context-stroke must take the use's STROKE")
        assertEquals(expected = red, actual = folded.stroke, message = "stroke=context-fill must take the use's FILL")
    }

    private fun rect(style: Style) =
        Build.rect(
            x = 0f,
            y = 0f,
            width = 10f,
            height = 10f,
            style = style,
        )
}
