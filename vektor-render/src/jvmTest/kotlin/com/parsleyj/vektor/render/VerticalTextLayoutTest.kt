package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.WritingMode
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
    private val black = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)

    @Test
    fun `latin glyphs stack down the block axis by their measured width`() {
        val chunks =
            layoutVerticalText(
                node = node(ResolvedTextRun(content = "ab", x = null, y = null, dx = 0f, dy = 0f, style = style())),
                measurer = measurer(),
            )
        val glyphs = chunks.single().glyphs
        assertEquals(expected = 2, actual = glyphs.size)
        assertTrue(actual = !glyphs[0].upright && !glyphs[1].upright, message = "Latin letters rotate in vertical text")
        assertEquals(expected = 100f, actual = glyphs[0].x, message = "the column holds the anchor x")
        assertEquals(expected = 30f, actual = glyphs[0].y, message = "the first glyph starts at the anchor y")
        val advance = glyphs[0].advance
        assertTrue(
            actual = abs(x = glyphs[1].y - (30f + advance)) < 0.01f,
            message = "a rotated glyph advances by its measured width; got ${glyphs[1].y} vs ${30f + advance}",
        )
    }

    /** @covers SVG11.10.7.2.01 */
    @Test
    fun `cjk glyphs stay upright and advance one em`() {
        val chunks =
            layoutVerticalText(
                node =
                    node(
                        ResolvedTextRun(
                            content = "日本",
                            x = null,
                            y = null,
                            dx = 0f,
                            dy = 0f,
                            style = style(fontSize = 64f),
                        ),
                    ),
                measurer = measurer(),
            )
        val glyphs = chunks.single().glyphs
        assertTrue(actual = glyphs.all { it.upright }, message = "CJK ideographs stay upright")
        assertEquals(expected = 30f, actual = glyphs[0].y)
        assertEquals(expected = 30f + 64f, actual = glyphs[1].y, message = "an upright glyph advances exactly one em")
    }

    @Test
    fun `text-anchor middle shifts the chunk up by half its block height`() {
        val chunks =
            layoutVerticalText(
                node =
                    node(
                        ResolvedTextRun(
                            content = "日本",
                            x = null,
                            y = null,
                            dx = 0f,
                            dy = 0f,
                            style = style(fontSize = 10f, anchor = TextAnchor.MIDDLE),
                        ),
                    ),
                measurer = measurer(),
            )
        val chunk = chunks.single()
        assertEquals(
            expected = -10f,
            actual = chunk.anchorShift,
            message = "two upright 10px glyphs = 20 block units; MIDDLE shifts −10",
        )
    }

    @Test
    fun `an absolute y reset opens a new chunk`() {
        val chunks =
            layoutVerticalText(
                node =
                    node(
                        ResolvedTextRun(content = "a", x = null, y = null, dx = 0f, dy = 0f, style = style()),
                        ResolvedTextRun(content = "b", x = null, y = 150f, dx = 0f, dy = 0f, style = style()),
                    ),
                measurer = measurer(),
            )
        assertEquals(expected = 2, actual = chunks.size, message = "the absolute y on run 2 opens a second chunk")
        assertEquals(
            expected = 150f,
            actual = chunks[1].glyphs.single().y,
            message = "the second chunk's pen resets to y=150",
        )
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
            fill = ResolvedPaint.Solid(color = black),
        )

    private fun node(vararg runs: ResolvedTextRun): TextLike =
        TextLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            anchor = Point(x = 100f, y = 30f),
            runs = persistentListOf(*runs),
            textAnchor = TextAnchor.START,
            writingMode = WritingMode.VERTICAL_RL,
            localBounds = Rect(x = 100f, y = 30f, width = 0f, height = 0f),
            opacity = 1f,
        )

    private fun measurer() = LineMeasurer(measurer = platformTextMeasurer().let(block = ::assertNotNull))
}
