package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.WritingMode
import com.parsleyj.vektor.render.internal.outbound.LineMeasurer
import com.parsleyj.vektor.render.internal.outbound.layoutVerticalText
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Pure unit pins for [layoutVerticalText]: per-glyph
 * block-axis stacking, upright-vs-rotated classification, the 1-em upright
 * advance, and block-axis anchoring. Font-fallback-tolerant like
 * `TextLayoutTest` — signs and relationships, not absolute glyph metrics.
 */
class VerticalTextLayoutTest {
    private val black = Color.Resolved(0f, 0f, 0f, 1f)

    @Test
    fun `latin glyphs stack down the block axis by their measured width`() {
        val chunks = layoutVerticalText(node(ResolvedTextRun("ab", null, null, 0f, 0f, style = style())), measurer())
        val glyphs = chunks.single().glyphs
        assertEquals(2, glyphs.size)
        assertTrue(!glyphs[0].upright && !glyphs[1].upright, "Latin letters rotate in vertical text")
        assertEquals(100f, glyphs[0].x, "the column holds the anchor x")
        assertEquals(30f, glyphs[0].y, "the first glyph starts at the anchor y")
        val advance = glyphs[0].advance
        assertTrue(
            abs(glyphs[1].y - (30f + advance)) < 0.01f,
            "a rotated glyph advances by its measured width; got ${glyphs[1].y} vs ${30f + advance}",
        )
    }

    /** @covers SVG11.10.7.2.01 */
    @Test
    fun `cjk glyphs stay upright and advance one em`() {
        val chunks = layoutVerticalText(node(ResolvedTextRun("日本", null, null, 0f, 0f, style = style(fontSize = 64f))), measurer())
        val glyphs = chunks.single().glyphs
        assertTrue(glyphs.all { it.upright }, "CJK ideographs stay upright")
        assertEquals(30f, glyphs[0].y)
        assertEquals(30f + 64f, glyphs[1].y, "an upright glyph advances exactly one em")
    }

    @Test
    fun `text-anchor middle shifts the chunk up by half its block height`() {
        val chunks =
            layoutVerticalText(
                node(ResolvedTextRun("日本", null, null, 0f, 0f, style = style(fontSize = 10f, anchor = TextAnchor.MIDDLE))),
                measurer(),
            )
        val chunk = chunks.single()
        assertEquals(-10f, chunk.anchorShift, "two upright 10px glyphs = 20 block units; MIDDLE shifts −10")
    }

    @Test
    fun `an absolute y reset opens a new chunk`() {
        val chunks =
            layoutVerticalText(
                node(
                    ResolvedTextRun("a", null, null, 0f, 0f, style = style()),
                    ResolvedTextRun("b", null, 150f, 0f, 0f, style = style()),
                ),
                measurer(),
            )
        assertEquals(2, chunks.size, "the absolute y on run 2 opens a second chunk")
        assertEquals(150f, chunks[1].glyphs.single().y, "the second chunk's pen resets to y=150")
    }

    private fun style(
        fontSize: Float = 24f,
        anchor: TextAnchor = TextAnchor.START,
    ): ResolvedTextStyle =
        ResolvedTextStyle(
            fontFamily = null,
            fontSize = fontSize,
            fontWeight = 400,
            fontStyle = FontStyle.NORMAL,
            textAnchor = anchor,
            fill = ResolvedPaint.Solid(black),
        )

    private fun node(vararg runs: ResolvedTextRun): TextLike =
        TextLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            anchor = Point(100f, 30f),
            runs = persistentListOf(*runs),
            textAnchor = TextAnchor.START,
            writingMode = WritingMode.VERTICAL_RL,
            localBounds = Rect(100f, 30f, 0f, 0f),
            opacity = 1f,
        )

    private fun measurer() = LineMeasurer(platformTextMeasurer().let(::assertNotNull))
}
