package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.internal.domain.foldUseLayer
import com.parsleyj.vektor.core.projection.internal.domain.substituteContextPaint
import com.parsleyj.vektor.core.style.Style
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
    private val red = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))
    private val blue = Paint.Solid(Color.Resolved(0f, 0f, 1f, 1f))

    @Test
    fun `context sentinels substitute with the supplied paints throughout the subtree`() {
        val tree =
            SvgG(
                nodeId = NodeId.mint(),
                children =
                    persistentListOf(
                        rect(Style(fill = Paint.ContextFill, stroke = Paint.ContextStroke)),
                    ),
            )
        val substituted = assertIs<SvgG>(substituteContextPaint(tree, contextFill = red, contextStroke = blue))
        val leaf = assertIs<SvgRect>(substituted.children.single())
        assertEquals(red, leaf.style.fill, "context-fill must substitute with the context element's fill")
        assertEquals(blue, leaf.style.stroke, "context-stroke must substitute with the context element's stroke")
    }

    @Test
    fun `null replacements lower the sentinels to plain inheritance`() {
        val leaf = rect(Style(fill = Paint.ContextFill, stroke = Paint.ContextStroke))
        val substituted = assertIs<SvgRect>(substituteContextPaint(leaf, contextFill = null, contextStroke = null))
        assertNull(substituted.style.fill, "an unset context fill lowers to inherit")
        assertNull(substituted.style.stroke, "an unset context stroke lowers to inherit")
    }

    @Test
    fun `non-sentinel paints pass through untouched with reference identity`() {
        val leaf = rect(Style(fill = red, stroke = Paint.None))
        val substituted = substituteContextPaint(leaf, contextFill = blue, contextStroke = blue)
        assertEquals(leaf, substituted, "a subtree without sentinels must be value-identical")
    }

    @Test
    fun `foldUseLayer resolves context sentinels against the use layer`() {
        val own = Style(fill = Paint.ContextFill, stroke = Paint.ContextStroke)
        val use = Style(fill = red, stroke = blue)
        val folded = own.foldUseLayer(use)
        assertEquals(red, folded.fill, "context-fill on the target must take the use's fill")
        assertEquals(blue, folded.stroke, "context-stroke on the target must take the use's stroke")
    }

    @Test
    fun `foldUseLayer crosses fill and stroke when the sentinel asks for the other paint`() {
        val own = Style(fill = Paint.ContextStroke, stroke = Paint.ContextFill)
        val use = Style(fill = red, stroke = blue)
        val folded = own.foldUseLayer(use)
        assertEquals(blue, folded.fill, "fill=context-stroke must take the use's STROKE")
        assertEquals(red, folded.stroke, "stroke=context-fill must take the use's FILL")
    }

    private fun rect(style: Style) =
        SvgRect(
            nodeId = NodeId.mint(),
            x = 0f,
            y = 0f,
            width = 10f,
            height = 10f,
            style = style,
        )
}
