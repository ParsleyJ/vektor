package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.TextLengthGroup
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.AlignmentBaseline
import com.parsleyj.vektor.core.style.DominantBaseline
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.TextAnchor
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
    private val black = Color.Resolved(0f, 0f, 0f, 1f)

    /** @covers SVG11.10.4.06 */
    @Test
    fun `spacing distributes the textLength delta over the inter-glyph gaps and hits the target extent`() {
        val target = 200f
        val node =
            textNode(
                run("a", x = ANCHOR_X, lengthGroup = 0),
                run("b", lengthGroup = 0),
                run("c", lengthGroup = 0),
                lengthGroups = listOf(TextLengthGroup(target, LengthAdjust.SPACING)),
            )

        val runs = layoutText(node, measurer()).chunks.single().runs

        assertEquals(3, runs.size)
        runs.forEach { assertClose(1f, it.scaleX, message = "SPACING never scales glyphs") }
        assertClose(ANCHOR_X + target, endOf(runs[2]), message = "the group ends exactly textLength after its start")
        val gap01 = runs[1].penX - endOf(runs[0])
        val gap12 = runs[2].penX - endOf(runs[1])
        assertClose(gap01, gap12, message = "the delta splits EVENLY over the gaps")
    }

    @Test
    fun `spacing compresses when textLength is shorter than the natural advance`() {
        val target = 10f
        val node =
            textNode(
                run("m", x = ANCHOR_X, lengthGroup = 0),
                run("m", lengthGroup = 0),
                run("m", lengthGroup = 0),
                lengthGroups = listOf(TextLengthGroup(target, LengthAdjust.SPACING)),
            )

        val runs = layoutText(node, measurer()).chunks.single().runs

        assertClose(ANCHOR_X + target, endOf(runs[2]), message = "a short textLength pulls the glyphs together")
        assertTrue(runs[1].penX < endOf(runs[0]), "the negative gap overlaps the glyphs; got ${runs[1].penX} vs ${endOf(runs[0])}")
    }

    @Test
    fun `spacing leaves a single-glyph group at its natural advance`() {
        val node =
            textNode(
                run("a", x = ANCHOR_X, lengthGroup = 0),
                lengthGroups = listOf(TextLengthGroup(200f, LengthAdjust.SPACING)),
            )

        val placed =
            layoutText(node, measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(1f, placed.scaleX, message = "no scaling")
        assertTrue(endOf(placed) < 100f, "a lone glyph has no gap to widen; natural end=${endOf(placed)}")
    }

    /** @covers SVG11.10.4.07 */
    @Test
    fun `spacingAndGlyphs scales every glyph by target over natural and hits the target extent`() {
        val target = 150f
        val node =
            textNode(
                run("a", x = ANCHOR_X, lengthGroup = 0),
                run("b", lengthGroup = 0),
                lengthGroups = listOf(TextLengthGroup(target, LengthAdjust.SPACING_AND_GLYPHS)),
            )

        val runs = layoutText(node, measurer()).chunks.single().runs

        assertEquals(2, runs.size)
        assertTrue(runs[0].scaleX > 1f, "stretching to a longer target scales glyphs up; got ${runs[0].scaleX}")
        assertClose(runs[0].scaleX, runs[1].scaleX, message = "one uniform scale for the whole group")
        assertClose(ANCHOR_X + target, endOf(runs[1]), message = "the scaled group ends exactly textLength after its start")
        assertClose(runs[1].penX, endOf(runs[0]), message = "scaled advances stay contiguous (no gaps introduced)")
    }

    @Test
    fun `runs outside any length group keep their natural advance`() {
        val target = 200f
        val node =
            textNode(
                run("a", x = ANCHOR_X, lengthGroup = 0),
                run("b", lengthGroup = 0),
                run("c"),
                lengthGroups = listOf(TextLengthGroup(target, LengthAdjust.SPACING)),
            )

        val runs = layoutText(node, measurer()).chunks.single().runs

        assertClose(ANCHOR_X + target, runs[2].penX, message = "the follower starts where the adjusted group ends")
        assertClose(1f, runs[2].scaleX, message = "the follower is not scaled")
    }

    /** @covers SVG11.10.9.2.01 */
    @Test
    fun `dominant-baseline hanging drops the glyphs below the pen by most of the ascent`() {
        val node = textNode(run("Hxg", style = style(dominantBaseline = DominantBaseline.HANGING)))

        val placed =
            layoutText(node, measurer())
                .chunks
                .single()
                .runs
                .single()

        val ascent = placed.layout.firstBaseline
        assertClose(ANCHOR_Y + 0.8f * ascent, placed.penY, message = "hanging ≈ 80% of the ascent above alphabetic")
    }

    @Test
    fun `dominant-baseline central centres the layout box on the pen`() {
        val node = textNode(run("Hxg", style = style(dominantBaseline = DominantBaseline.CENTRAL)))

        val placed =
            layoutText(node, measurer())
                .chunks
                .single()
                .runs
                .single()

        val ascent = placed.layout.firstBaseline
        val descent =
            placed.layout.size.height
                .toFloat() - ascent
        assertClose(ANCHOR_Y + (ascent - descent) / 2f, placed.penY, message = "central = the layout-box centre on the pen")
    }

    @Test
    fun `dominant-baseline text-after-edge lifts the glyphs so the box bottom sits on the pen`() {
        val node = textNode(run("Hxg", style = style(dominantBaseline = DominantBaseline.TEXT_AFTER_EDGE)))

        val placed =
            layoutText(node, measurer())
                .chunks
                .single()
                .runs
                .single()

        val ascent = placed.layout.firstBaseline
        val descent =
            placed.layout.size.height
                .toFloat() - ascent
        assertClose(ANCHOR_Y - descent, placed.penY, message = "after-edge = one descent above the pen")
        assertTrue(placed.penY < ANCHOR_Y, "the run lifts above the pen")
    }

    @Test
    fun `dominant ideographic uses em box bottom rather than layout box bottom`() {
        val fontSize = 24f
        val node =
            textNode(
                run("Hxg", style = style(fontSize = fontSize, dominantBaseline = DominantBaseline.IDEOGRAPHIC)),
                run("Hxg", style = style(fontSize = fontSize, dominantBaseline = DominantBaseline.TEXT_AFTER_EDGE)),
            )
        val runs = layoutText(node, measurer()).chunks.single().runs
        val height =
            runs[0]
                .layout.size.height
                .toFloat()
        val descent = height - runs[0].layout.firstBaseline
        assertClose(ANCHOR_Y - fontSize * descent / height, runs[0].penY)
        assertClose(ANCHOR_Y - descent, runs[1].penY)
        assertTrue(abs(runs[0].penY - runs[1].penY) > 0.01f)
    }

    @Test
    fun `alignment ideographic uses em box bottom rather than layout box bottom`() {
        val fontSize = 24f
        val node =
            textNode(
                run("Hxg", style = style(fontSize = fontSize, alignmentBaseline = AlignmentBaseline.IDEOGRAPHIC)),
                run("Hxg", style = style(fontSize = fontSize, alignmentBaseline = AlignmentBaseline.TEXT_AFTER_EDGE)),
            )
        val runs = layoutText(node, measurer()).chunks.single().runs
        val height =
            runs[0]
                .layout.size.height
                .toFloat()
        val descent = height - runs[0].layout.firstBaseline
        assertClose(ANCHOR_Y - fontSize * descent / height, runs[0].penY)
        assertClose(ANCHOR_Y - descent, runs[1].penY)
        assertTrue(abs(runs[0].penY - runs[1].penY) > 0.01f)
    }

    @Test
    fun `dominant-baseline middle offsets by a quarter of the font size`() {
        val fontSize = 24f
        val node = textNode(run("Hxg", style = style(fontSize = fontSize, dominantBaseline = DominantBaseline.MIDDLE)))

        val placed =
            layoutText(node, measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(ANCHOR_Y + fontSize * 0.25f, placed.penY, message = "middle ≈ half the x-height (≈ fontSize/4) above alphabetic")
    }

    /** @covers SVG11.10.9.2.02 */
    @Test
    fun `a non-baseline alignment-baseline wins over the dominant-baseline`() {
        val node =
            textNode(
                run(
                    "Hxg",
                    style =
                        style(
                            dominantBaseline = DominantBaseline.HANGING,
                            alignmentBaseline = AlignmentBaseline.ALPHABETIC,
                        ),
                ),
            )

        val placed =
            layoutText(node, measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(ANCHOR_Y, placed.penY, message = "alignment-baseline=alphabetic pins the pen despite the hanging dominant")
    }

    @Test
    fun `auto baselines leave the pen y untouched`() {
        val node = textNode(run("Hxg"))

        val placed =
            layoutText(node, measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(ANCHOR_Y, placed.penY, message = "AUTO/BASELINE = the alphabetic pen")
    }

    /** Asserts [actual] is within [epsilon] of [expected]; render module cannot import core testutil. */
    private fun assertClose(
        expected: Float,
        actual: Float,
        epsilon: Float = 1e-2f,
        message: String = "",
    ) {
        assertTrue(
            abs(expected - actual) <= epsilon,
            "$message expected=$expected actual=$actual (epsilon=$epsilon)",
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
            fill = black,
            dominantBaseline = dominantBaseline,
            alignmentBaseline = alignmentBaseline,
        )

    private fun run(
        content: String,
        x: Float? = null,
        lengthGroup: Int? = null,
        style: ResolvedTextStyle = style(),
    ): ResolvedTextRun = ResolvedTextRun(content, x, null, 0f, 0f, style = style, lengthGroup = lengthGroup)

    private fun textNode(
        vararg runs: ResolvedTextRun,
        lengthGroups: List<TextLengthGroup> = emptyList(),
    ): TextLike =
        TextLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            anchor = Point(ANCHOR_X, ANCHOR_Y),
            runs = persistentListOf(*runs),
            textAnchor = TextAnchor.START,
            localBounds = Rect(ANCHOR_X, ANCHOR_Y, 0f, 0f),
            opacity = 1f,
            lengthGroups = persistentListOf(*lengthGroups.toTypedArray()),
        )

    private fun measurer() = platformTextMeasurer().let(::assertNotNull)

    /** The pen x AFTER [placed]'s adjusted advance (start + width·scaleX). */
    private fun endOf(placed: PlacedRun): Float =
        placed.penX +
            placed.layout.size.width
                .toFloat() * placed.scaleX

    private companion object {
        const val ANCHOR_X = 10f
        const val ANCHOR_Y = 40f
    }
}
