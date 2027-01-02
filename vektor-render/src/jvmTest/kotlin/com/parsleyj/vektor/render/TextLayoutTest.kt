package com.parsleyj.vektor.render

import androidx.compose.ui.text.MultiParagraph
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
import com.parsleyj.vektor.render.internal.outbound.LineMeasurer
import com.parsleyj.vektor.render.internal.outbound.layoutText
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Pure unit pins for the extracted [layoutText] — the
 * SVG-pen-space layout previously inlined in
 * `ComposeCanvasRenderer.drawTextNode`. These assert the layout MATH
 * (chunk boundaries, pen advance, anchor shift, baseline fold) directly
 * on the data holders, with no `DrawScope`, so the pixel-level
 * `TextRenderTest` is no longer the only witness to the pen model.
 *
 * This is a behaviour-PRESERVING extraction: every position asserted
 * here must equal the value `drawTextNode` computed inline before the
 * extraction (plan §4 / §5.1).
 *
 * Assertions are font-fallback-tolerant — they pin signs, relationships
 * and exact pen-reset coordinates (which do not depend on glyph metrics),
 * never absolute glyph widths (which diverge per platform font). This
 * mirrors `TextRenderTest`'s tolerance philosophy.
 */
class TextLayoutTest {
    private val black = Color.Resolved(0f, 0f, 0f, 1f)

    @Test
    fun `mixed direction negative spacing stays on one baseline`() {
        for (content in listOf("abc שלום def", "שלום abc שלום")) {
            val natural =
                layoutText(textNode(100f, 40f, run(content)), measurer())
                    .chunks
                    .single()
                    .runs
                    .single()
                    .advance
            for (spacing in listOf(-1f, -2f, -30f)) {
                for (anchor in TextAnchor.entries) {
                    val layout =
                        layoutText(
                            textNode(100f, 40f, run(content, style = style(anchor = anchor, letterSpacing = spacing))),
                            measurer(),
                        )
                    val chunk = layout.chunks.single()
                    val line = chunk.runs.single().line
                    val label = "$content spacing=$spacing anchor=$anchor"
                    assertEquals(1, line.layout.lineCount, label)
                    for (index in content.indices) {
                        assertEquals(0, line.layout.getLineForOffset(index), label)
                    }
                    if (spacing != -30f) {
                        assertClose(natural + content.length * spacing, line.advance, epsilon = 0.1f, message = label)
                    }
                    val expectedShift =
                        when (anchor) {
                            TextAnchor.START -> 0f
                            TextAnchor.MIDDLE -> -line.advance / 2f
                            TextAnchor.END -> -line.advance
                        }
                    assertClose(expectedShift, chunk.anchorShift, message = label)
                }
            }
        }
    }

    /**
     * Split runs stay in logical order, while bidi reorders letters within each run.
     * Chunk-level bidi is expected to flip this ordering to match the whole run.
     */
    @Test
    fun `split runs keep logical order while letters reorder within each run`() {
        val whole = layoutText(textNode(100f, 40f, run("שלום")), measurer()).chunks.single()
        val split = layoutText(textNode(100f, 40f, run("של"), run("ום")), measurer()).chunks.single()
        val expected = whole.runs.single()
        val actual = split.runs
        val firstX = actual[0].penX + split.anchorShift - actual[0].line.left
        val secondX = actual[1].penX + split.anchorShift - actual[1].line.left
        val splitPositions =
            listOf(
                firstX +
                    actual[0]
                        .line.layout
                        .getBoundingBox(0)
                        .left,
                firstX +
                    actual[0]
                        .line.layout
                        .getBoundingBox(1)
                        .left,
                secondX +
                    actual[1]
                        .line.layout
                        .getBoundingBox(0)
                        .left,
                secondX +
                    actual[1]
                        .line.layout
                        .getBoundingBox(1)
                        .left,
            )
        val wholeFirstX =
            expected.penX + whole.anchorShift - expected.line.left +
                expected.line.layout
                    .getBoundingBox(0)
                    .left

        assertTrue(splitPositions[0] > splitPositions[1], "first run is RTL")
        assertTrue(splitPositions[2] > splitPositions[3], "second run is RTL")
        assertTrue(splitPositions[0] < splitPositions[3], "runs remain in logical order")
        assertTrue(wholeFirstX > splitPositions[0] + 0.1f, "whole-run order differs")
    }

    /** @covers SVG11.10.4.01 */
    @Test
    fun `single START run lays out one chunk anchored at the pen origin`() {
        val node = textNode(10f, 40f, run("Hxg", style = style(anchor = TextAnchor.START)))

        val layout = layoutText(node, measurer())

        assertEquals(1, layout.chunks.size, "a single run is one chunk")
        val chunk = layout.chunks.single()
        assertEquals(1, chunk.runs.size, "the chunk holds the one run")
        assertClose(0f, chunk.anchorShift, message = "START anchorShift is 0")
        assertClose(10f, chunk.runs.single().penX, message = "penX starts at the anchor x")
        assertTrue(chunk.runs.single().advance > 0f, "the run was measured to a positive width")
    }

    /** @covers SVG11.10.9.1.01, SVG11.10.9.1.03 */
    @Test
    fun `anchorShift is 0 for START, -width for END, -width over 2 for MIDDLE`() {
        val content = "mmmm"
        val start = layoutText(textNode(100f, 40f, run(content, style = style(anchor = TextAnchor.START))), measurer())
        val middle = layoutText(textNode(100f, 40f, run(content, style = style(anchor = TextAnchor.MIDDLE))), measurer())
        val end = layoutText(textNode(100f, 40f, run(content, style = style(anchor = TextAnchor.END))), measurer())

        val startShift = start.chunks.single().anchorShift
        val middleShift = middle.chunks.single().anchorShift
        val endShift = end.chunks.single().anchorShift

        assertClose(0f, startShift, message = "START does not shift")
        assertTrue(middleShift < 0f, "MIDDLE shifts left of the anchor; got $middleShift")
        assertTrue(endShift < 0f, "END shifts left of the anchor; got $endShift")
        // The whole-chunk width is identical across the three (same text);
        // the fold is START 0 / MIDDLE -w/2 / END -w, so end == 2*middle.
        assertClose(2f * middleShift, endShift, message = "END shift is twice the MIDDLE shift")
    }

    @Test
    fun `anchor comes from the first run's style, not the node-level textAnchor`() {
        // Node-level textAnchor is START but the run's own style says END:
        // the inline code reads first.run.style.textAnchor (plan §4.3), so
        // the END shift must apply.
        val node =
            textNode(
                100f,
                40f,
                run("mmmm", style = style(anchor = TextAnchor.END)),
                nodeTextAnchor = TextAnchor.START,
            )

        val layout = layoutText(node, measurer())

        assertTrue(
            layout.chunks.single().anchorShift < 0f,
            "the run-style END anchor wins over the node-level START; got ${layout.chunks.single().anchorShift}",
        )
    }

    @Test
    fun `an absolute x reset starts a new chunk anchored at that x`() {
        val node =
            textNode(
                10f,
                40f,
                run("a"),
                run("b", x = 150f),
            )

        val layout = layoutText(node, measurer())

        assertEquals(2, layout.chunks.size, "the absolute x on run 2 opens a second chunk")
        assertClose(
            10f,
            layout.chunks[0]
                .runs
                .single()
                .penX,
            message = "first chunk anchored at the node anchor",
        )
        assertClose(
            150f,
            layout.chunks[1]
                .runs
                .single()
                .penX,
            message = "second chunk's pen resets to x=150",
        )
    }

    /** @covers SVG11.10.4.03 */
    @Test
    fun `a relative dx run stays in the same chunk and advances the pen monotonically`() {
        val node =
            textNode(
                10f,
                40f,
                run("a"),
                run("b", dx = 5f),
            )

        val layout = layoutText(node, measurer())

        assertEquals(1, layout.chunks.size, "dx (no absolute x) keeps both runs in one chunk")
        val runs = layout.chunks.single().runs
        assertEquals(2, runs.size, "both runs placed in the chunk")
        assertClose(10f, runs[0].penX, message = "first run at the anchor")
        // run 2 pen = anchor + run1.width + dx; strictly right of run 1.
        assertTrue(runs[1].penX > runs[0].penX, "the pen advances; got ${runs[0].penX} then ${runs[1].penX}")
        assertClose(
            runs[0].penX + runs[0].advance + 5f,
            runs[1].penX,
            message = "run 2 pen = run1 origin + run1 width + dx",
        )
    }

    @Test
    fun `a line break after a run does not take back its advance`() {
        val runs =
            layoutText(textNode(10f, 40f, run("Hxg"), run("Hxg\n"), run("a")), measurer())
                .chunks
                .single()
                .runs

        assertClose(runs[0].advance, runs[1].advance, message = "the break adds no width and removes none")
        assertClose(runs[1].penX + runs[1].advance, runs[2].penX, message = "the next run starts after the text")
    }

    @Test
    fun `eight texts in one style keep their layouts from draw to draw`() {
        assertLayoutsKept(List(8) { run("Text $it") })
    }

    @Test
    fun `eight texts in eight styles keep their layouts from draw to draw`() {
        assertLayoutsKept(List(8) { run("Text $it", style = style(fontSize = 20f + it)) })
    }

    @Test
    fun `penY is the baseline and the line starts above it`() {
        val node = textNode(10f, 40f, run("Hxg"))

        val placed =
            layoutText(node, measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(40f, placed.penY, message = "penY is the SVG baseline y")
        assertTrue(placed.line.ascent > 0f, "the measured ascent is positive")
    }

    @Test
    fun `a fill-none run is still laid out with a position (the skip is a draw concern)`() {
        val node = textNode(10f, 40f, run("ghost", style = style(fill = ResolvedPaint.None)))

        val layout = layoutText(node, measurer())

        assertEquals(1, layout.chunks.size, "a paintless run is still placed")
        val placed =
            layout.chunks
                .single()
                .runs
                .single()
        assertClose(10f, placed.penX, message = "the run has a pen position even though it will not be painted")
        assertEquals(ResolvedPaint.None, placed.run.style.fill, "layout keeps the missing fill; the skip happens at draw time")
    }

    /** Asserts [actual] is within [epsilon] of [expected]; render module cannot import core testutil. */
    private fun assertLayoutsKept(texts: List<ResolvedTextRun>) {
        val measurer = measurer()
        val first = drawnParagraphs(texts, measurer)
        val second = drawnParagraphs(texts, measurer)
        val laidOutAgain = texts.indices.filter { first[it] !== second[it] }
        assertTrue(laidOutAgain.isEmpty(), "texts laid out again at the second draw: $laidOutAgain")
    }

    /** What a draw of [texts], each an element of its own, takes from the shared measurer. */
    private fun drawnParagraphs(texts: List<ResolvedTextRun>, measurer: LineMeasurer): List<MultiParagraph> {
        return texts.map { text ->
            layoutText(textNode(10f, 40f, text), measurer)
                .chunks
                .single()
                .runs
                .single()
                .line.layout.multiParagraph
        }
    }

    private fun assertClose(
        expected: Float,
        actual: Float,
        epsilon: Float = 1e-3f,
        message: String = "",
    ) {
        assertTrue(
            abs(expected - actual) <= epsilon,
            "$message expected=$expected actual=$actual (epsilon=$epsilon)",
        )
    }

    private fun style(
        anchor: TextAnchor = TextAnchor.START,
        fill: ResolvedPaint = ResolvedPaint.Solid(black),
        fontSize: Float = 24f,
        letterSpacing: Float = 0f,
    ): ResolvedTextStyle =
        ResolvedTextStyle(
            fontFamily = null,
            fontSize = fontSize,
            fontWeight = 400,
            fontStyle = FontStyle.NORMAL,
            textAnchor = anchor,
            fill = fill,
            letterSpacing = letterSpacing,
        )

    private fun run(
        content: String,
        x: Float? = null,
        y: Float? = null,
        dx: Float = 0f,
        dy: Float = 0f,
        style: ResolvedTextStyle = style(),
    ): ResolvedTextRun = ResolvedTextRun(content, x, y, dx, dy, style = style)

    private fun textNode(
        anchorX: Float,
        anchorY: Float,
        vararg runs: ResolvedTextRun,
        nodeTextAnchor: TextAnchor = TextAnchor.START,
        opacity: Float = 1f,
    ): TextLike =
        TextLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            anchor = Point(anchorX, anchorY),
            runs = persistentListOf(*runs),
            textAnchor = nodeTextAnchor,
            // Glyph-less estimate placeholder: these tests assert chunk/pen
            // layout, which does not depend on localBounds. A degenerate rect
            // at the anchor stands in for the projector's core estimate.
            localBounds = Rect(anchorX, anchorY, 0f, 0f),
            opacity = opacity,
        )

    private fun measurer() = LineMeasurer(platformTextMeasurer().let(::assertNotNull))
}
