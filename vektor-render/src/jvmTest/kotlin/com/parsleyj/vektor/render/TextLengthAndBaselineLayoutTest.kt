package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextLengthGroup
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.LengthAdjust
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.render.internal.outbound.LineMeasurer
import com.parsleyj.vektor.render.internal.outbound.PlacedRun
import com.parsleyj.vektor.render.internal.outbound.layoutText
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Pure unit pins for the T2 layout math: the
 * `textLength` delta distribution ([TextLengthGroup] → [PlacedRun.scaleX]
 * / extra pen advance) and the dominant/alignment-baseline pen-y offsets,
 * asserted directly on [layoutText]'s data holders with no `DrawScope`.
 *
 * Assertions follow `TextLayoutTest`'s font-fallback tolerance: they pin
 * relationships and exact target extents (which the adjustment must hit
 * REGARDLESS of natural glyph widths), never absolute glyph widths.
 */
class TextLengthAndBaselineLayoutTest {
    private val black = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)

    /** @covers SVG11.10.4.06 */
    @Test
    fun `spacing distributes the textLength delta over the inter-glyph gaps and hits the target extent`() {
        val target = 200f
        val node =
            textNode(
                run(content = "a", x = ANCHOR_X, lengthGroup = 0),
                run(content = "b", lengthGroup = 0),
                run(content = "c", lengthGroup = 0),
                lengthGroups = listOf(element = TextLengthGroup(targetLength = target, adjust = LengthAdjust.SPACING)),
            )

        val runs = layoutText(node = node, measurer = measurer()).chunks.single().runs

        assertEquals(expected = 3, actual = runs.size)
        runs.forEach { assertClose(expected = 1f, actual = it.scaleX, message = "SPACING never scales glyphs") }
        assertClose(
            expected = ANCHOR_X + target,
            actual = endOf(placed = runs[2]),
            message = "the group ends exactly textLength after its start",
        )
        val gap01 = runs[1].penX - endOf(placed = runs[0])
        val gap12 = runs[2].penX - endOf(placed = runs[1])
        assertClose(expected = gap01, actual = gap12, message = "the delta splits EVENLY over the gaps")
    }

    @Test
    fun `spacing compresses when textLength is shorter than the natural advance`() {
        val target = 10f
        val node =
            textNode(
                run(content = "m", x = ANCHOR_X, lengthGroup = 0),
                run(content = "m", lengthGroup = 0),
                run(content = "m", lengthGroup = 0),
                lengthGroups = listOf(element = TextLengthGroup(targetLength = target, adjust = LengthAdjust.SPACING)),
            )

        val runs = layoutText(node = node, measurer = measurer()).chunks.single().runs

        assertClose(
            expected = ANCHOR_X + target,
            actual = endOf(placed = runs[2]),
            message = "a short textLength pulls the glyphs together",
        )
        assertTrue(
            actual = runs[1].penX < endOf(placed = runs[0]),
            message = "the negative gap overlaps the glyphs; got ${runs[1].penX} vs ${endOf(placed = runs[0])}",
        )
    }

    @Test
    fun `spacing leaves a single-glyph group at its natural advance`() {
        val node =
            textNode(
                run(content = "a", x = ANCHOR_X, lengthGroup = 0),
                lengthGroups = listOf(element = TextLengthGroup(targetLength = 200f, adjust = LengthAdjust.SPACING)),
            )

        val placed =
            layoutText(node = node, measurer = measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(expected = 1f, actual = placed.scaleX, message = "no scaling")
        assertTrue(
            actual = endOf(placed = placed) < 100f,
            message = "a lone glyph has no gap to widen; natural end=${endOf(placed = placed)}",
        )
    }

    /** @covers SVG11.10.4.07 */
    @Test
    fun `spacingAndGlyphs scales every glyph by target over natural and hits the target extent`() {
        val target = 150f
        val node =
            textNode(
                run(content = "a", x = ANCHOR_X, lengthGroup = 0),
                run(content = "b", lengthGroup = 0),
                lengthGroups =
                    listOf(
                        element = TextLengthGroup(targetLength = target, adjust = LengthAdjust.SPACING_AND_GLYPHS),
                    ),
            )

        val runs = layoutText(node = node, measurer = measurer()).chunks.single().runs

        assertEquals(expected = 2, actual = runs.size)
        assertTrue(
            actual = runs[0].scaleX > 1f,
            message = "stretching to a longer target scales glyphs up; got ${runs[0].scaleX}",
        )
        assertClose(
            expected = runs[0].scaleX,
            actual = runs[1].scaleX,
            message = "one uniform scale for the whole group",
        )
        assertClose(
            expected = ANCHOR_X + target,
            actual = endOf(placed = runs[1]),
            message = "the scaled group ends exactly textLength after its start",
        )
        assertClose(
            expected = runs[1].penX,
            actual = endOf(placed = runs[0]),
            message = "scaled advances stay contiguous (no gaps introduced)",
        )
    }

    @Test
    fun `runs outside any length group keep their natural advance`() {
        val target = 200f
        val node =
            textNode(
                run(content = "a", x = ANCHOR_X, lengthGroup = 0),
                run(content = "b", lengthGroup = 0),
                run(content = "c"),
                lengthGroups = listOf(element = TextLengthGroup(targetLength = target, adjust = LengthAdjust.SPACING)),
            )

        val runs = layoutText(node = node, measurer = measurer()).chunks.single().runs

        assertClose(
            expected = ANCHOR_X + target,
            actual = runs[2].penX,
            message = "the follower starts where the adjusted group ends",
        )
        assertClose(expected = 1f, actual = runs[2].scaleX, message = "the follower is not scaled")
    }

    /** @covers SVG11.10.9.2.01 */
    @Test
    fun `dominant-baseline hanging drops the glyphs below the pen by most of the ascent`() {
        val node = textNode(run(content = "Hxg", style = style(dominantBaseline = DominantBaseline.HANGING)))

        val placed =
            layoutText(node = node, measurer = measurer())
                .chunks
                .single()
                .runs
                .single()

        val ascent = placed.line.ascent
        assertClose(
            expected = ANCHOR_Y + 0.8f * ascent,
            actual = placed.penY,
            message = "hanging ≈ 80% of the ascent above alphabetic",
        )
    }

    @Test
    fun `dominant-baseline central centres the line on the pen`() {
        val node = textNode(run(content = "Hxg", style = style(dominantBaseline = DominantBaseline.CENTRAL)))

        val placed =
            layoutText(node = node, measurer = measurer())
                .chunks
                .single()
                .runs
                .single()

        val ascent = placed.line.ascent
        val descent = placed.line.descent
        assertClose(
            expected = ANCHOR_Y + (ascent - descent) / 2f,
            actual = placed.penY,
            message = "central = the line's centre on the pen",
        )
    }

    @Test
    fun `dominant-baseline text-after-edge lifts the glyphs so the line bottom sits on the pen`() {
        val node = textNode(run(content = "Hxg", style = style(dominantBaseline = DominantBaseline.TEXT_AFTER_EDGE)))

        val placed =
            layoutText(node = node, measurer = measurer())
                .chunks
                .single()
                .runs
                .single()

        val ascent = placed.line.ascent
        val descent = placed.line.descent
        assertClose(
            expected = ANCHOR_Y - descent,
            actual = placed.penY,
            message = "after-edge = one descent above the pen",
        )
        assertTrue(actual = placed.penY < ANCHOR_Y, message = "the run lifts above the pen")
    }

    @Test
    fun `dominant ideographic uses em box bottom rather than line bottom`() {
        val fontSize = 24f
        val node =
            textNode(
                run(
                    content = "Hxg",
                    style = style(fontSize = fontSize, dominantBaseline = DominantBaseline.IDEOGRAPHIC),
                ),
                run(
                    content = "Hxg",
                    style = style(fontSize = fontSize, dominantBaseline = DominantBaseline.TEXT_AFTER_EDGE),
                ),
            )
        val runs = layoutText(node = node, measurer = measurer()).chunks.single().runs
        val descent = runs[0].line.descent
        val height = runs[0].line.ascent + descent
        assertClose(expected = ANCHOR_Y - fontSize * descent / height, actual = runs[0].penY)
        assertClose(expected = ANCHOR_Y - descent, actual = runs[1].penY)
        assertTrue(actual = abs(x = runs[0].penY - runs[1].penY) > 0.01f)
    }

    @Test
    fun `alignment ideographic uses em box bottom rather than line bottom`() {
        val fontSize = 24f
        val node =
            textNode(
                run(
                    content = "Hxg",
                    style = style(fontSize = fontSize, alignmentBaseline = AlignmentBaseline.IDEOGRAPHIC),
                ),
                run(
                    content = "Hxg",
                    style = style(fontSize = fontSize, alignmentBaseline = AlignmentBaseline.TEXT_AFTER_EDGE),
                ),
            )
        val runs = layoutText(node = node, measurer = measurer()).chunks.single().runs
        val descent = runs[0].line.descent
        val height = runs[0].line.ascent + descent
        assertClose(expected = ANCHOR_Y - fontSize * descent / height, actual = runs[0].penY)
        assertClose(expected = ANCHOR_Y - descent, actual = runs[1].penY)
        assertTrue(actual = abs(x = runs[0].penY - runs[1].penY) > 0.01f)
    }

    @Test
    fun `dominant-baseline middle offsets by a quarter of the font size`() {
        val fontSize = 24f
        val node =
            textNode(
                run(content = "Hxg", style = style(fontSize = fontSize, dominantBaseline = DominantBaseline.MIDDLE)),
            )

        val placed =
            layoutText(node = node, measurer = measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(
            expected = ANCHOR_Y + fontSize * 0.25f,
            actual = placed.penY,
            message = "middle ≈ half the x-height (≈ fontSize/4) above alphabetic",
        )
    }

    /** @covers SVG11.10.9.2.02 */
    @Test
    fun `a non-baseline alignment-baseline wins over the dominant-baseline`() {
        val node =
            textNode(
                run(
                    content = "Hxg",
                    style =
                        style(
                            dominantBaseline = DominantBaseline.HANGING,
                            alignmentBaseline = AlignmentBaseline.ALPHABETIC,
                        ),
                ),
            )

        val placed =
            layoutText(node = node, measurer = measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(
            expected = ANCHOR_Y,
            actual = placed.penY,
            message = "alignment-baseline=alphabetic pins the pen despite the hanging dominant",
        )
    }

    @Test
    fun `auto baselines leave the pen y untouched`() {
        val node = textNode(run(content = "Hxg"))

        val placed =
            layoutText(node = node, measurer = measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(expected = ANCHOR_Y, actual = placed.penY, message = "AUTO/BASELINE = the alphabetic pen")
    }

    /** Asserts [actual] is within [epsilon] of [expected]; render module cannot import core testutil. */
    private fun assertClose(
        expected: Float,
        actual: Float,
        epsilon: Float = 1e-2f,
        message: String = "",
    ) {
        assertTrue(
            actual = abs(x = expected - actual) <= epsilon,
            message = "$message expected=$expected actual=$actual (epsilon=$epsilon)",
        )
    }

    private fun style(
        fontSize: Float = 24f,
        dominantBaseline: DominantBaseline = DominantBaseline.AUTO,
        alignmentBaseline: AlignmentBaseline = AlignmentBaseline.BASELINE,
    ): ResolvedTextStyle =
        ResolvedTextStyle(
            fontFamily = null,
            fontSize = fontSize,
            fontWeight = 400,
            fontStyle = FontStyle.NORMAL,
            textAnchor = TextAnchor.START,
            fill = ResolvedPaint.Solid(color = black),
            dominantBaseline = dominantBaseline,
            alignmentBaseline = alignmentBaseline,
        )

    private fun run(
        content: String,
        x: Float? = null,
        lengthGroup: Int? = null,
        style: ResolvedTextStyle = style(),
    ): ResolvedTextRun =
        ResolvedTextRun(content = content, x = x, y = null, dx = 0f, dy = 0f, style = style, lengthGroup = lengthGroup)

    private fun textNode(
        vararg runs: ResolvedTextRun,
        lengthGroups: List<TextLengthGroup> = emptyList(),
    ): TextLike =
        TextLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            anchor = Point(x = ANCHOR_X, y = ANCHOR_Y),
            runs = persistentListOf(*runs),
            textAnchor = TextAnchor.START,
            localBounds = Rect(x = ANCHOR_X, y = ANCHOR_Y, width = 0f, height = 0f),
            opacity = 1f,
            lengthGroups = persistentListOf(*lengthGroups.toTypedArray()),
        )

    private fun measurer() = LineMeasurer(measurer = platformTextMeasurer().let(block = ::assertNotNull))

    /** The pen x AFTER [placed]'s adjusted advance (start + width·scaleX). */
    private fun endOf(placed: PlacedRun): Float = placed.penX + placed.advance

    private companion object {
        const val ANCHOR_X = 10f
        const val ANCHOR_Y = 40f
    }
}
