package com.parsleyj.vektor.render

import androidx.compose.ui.text.MultiParagraph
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
    private val black = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)

    @Test
    fun `mixed direction negative spacing stays on one baseline`() {
        for (content in listOf("abc שלום def", "שלום abc שלום")) {
            val natural =
                layoutText(
                    node = textNode(anchorX = 100f, anchorY = 40f, run(content = content)),
                    measurer = measurer(),
                ).chunks
                    .single()
                    .runs
                    .single()
                    .advance
            for (spacing in listOf(-1f, -2f, -30f)) {
                for (anchor in TextAnchor.entries) {
                    val layout =
                        layoutText(
                            node =
                                textNode(
                                    anchorX = 100f,
                                    anchorY = 40f,
                                    run(content = content, style = style(anchor = anchor, letterSpacing = spacing)),
                                ),
                            measurer = measurer(),
                        )
                    val chunk = layout.chunks.single()
                    val line = chunk.runs.single().line
                    val label = "$content spacing=$spacing anchor=$anchor"
                    assertEquals(expected = 1, actual = line.layout.lineCount, message = label)
                    for (index in content.indices) {
                        assertEquals(
                            expected = 0,
                            actual = line.layout.getLineForOffset(offset = index),
                            message = label,
                        )
                    }
                    if (spacing != -30f) {
                        assertClose(
                            expected = natural + content.length * spacing,
                            actual = line.advance,
                            epsilon = 0.1f,
                            message = label,
                        )
                    }
                    val expectedShift =
                        when (anchor) {
                            TextAnchor.START -> 0f
                            TextAnchor.MIDDLE -> -line.advance / 2f
                            TextAnchor.END -> -line.advance
                        }
                    assertClose(expected = expectedShift, actual = chunk.anchorShift, message = label)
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
        val whole =
            layoutText(
                node = textNode(anchorX = 100f, anchorY = 40f, run(content = "שלום")),
                measurer = measurer(),
            ).chunks.single()
        val split =
            layoutText(
                node = textNode(anchorX = 100f, anchorY = 40f, run(content = "של"), run(content = "ום")),
                measurer = measurer(),
            ).chunks.single()
        val expected = whole.runs.single()
        val actual = split.runs
        val firstX = actual[0].penX + split.anchorShift - actual[0].line.left
        val secondX = actual[1].penX + split.anchorShift - actual[1].line.left
        val splitPositions =
            listOf(
                firstX +
                    actual[0]
                        .line.layout
                        .getBoundingBox(offset = 0)
                        .left,
                firstX +
                    actual[0]
                        .line.layout
                        .getBoundingBox(offset = 1)
                        .left,
                secondX +
                    actual[1]
                        .line.layout
                        .getBoundingBox(offset = 0)
                        .left,
                secondX +
                    actual[1]
                        .line.layout
                        .getBoundingBox(offset = 1)
                        .left,
            )
        val wholeFirstX =
            expected.penX + whole.anchorShift - expected.line.left +
                expected.line.layout
                    .getBoundingBox(offset = 0)
                    .left

        assertTrue(actual = splitPositions[0] > splitPositions[1], message = "first run is RTL")
        assertTrue(actual = splitPositions[2] > splitPositions[3], message = "second run is RTL")
        assertTrue(actual = splitPositions[0] < splitPositions[3], message = "runs remain in logical order")
        assertTrue(actual = wholeFirstX > splitPositions[0] + 0.1f, message = "whole-run order differs")
    }

    /** @covers SVG11.10.4.01 */
    @Test
    fun `single START run lays out one chunk anchored at the pen origin`() {
        val node =
            textNode(anchorX = 10f, anchorY = 40f, run(content = "Hxg", style = style(anchor = TextAnchor.START)))

        val layout = layoutText(node = node, measurer = measurer())

        assertEquals(expected = 1, actual = layout.chunks.size, message = "a single run is one chunk")
        val chunk = layout.chunks.single()
        assertEquals(expected = 1, actual = chunk.runs.size, message = "the chunk holds the one run")
        assertClose(expected = 0f, actual = chunk.anchorShift, message = "START anchorShift is 0")
        assertClose(expected = 10f, actual = chunk.runs.single().penX, message = "penX starts at the anchor x")
        assertTrue(actual = chunk.runs.single().advance > 0f, message = "the run was measured to a positive width")
    }

    /** @covers SVG11.10.9.1.01, SVG11.10.9.1.03 */
    @Test
    fun `anchorShift is 0 for START, -width for END, -width over 2 for MIDDLE`() {
        val content = "mmmm"
        val start =
            layoutText(
                node =
                    textNode(
                        anchorX = 100f,
                        anchorY = 40f,
                        run(content = content, style = style(anchor = TextAnchor.START)),
                    ),
                measurer = measurer(),
            )
        val middle =
            layoutText(
                node =
                    textNode(
                        anchorX = 100f,
                        anchorY = 40f,
                        run(content = content, style = style(anchor = TextAnchor.MIDDLE)),
                    ),
                measurer = measurer(),
            )
        val end =
            layoutText(
                node =
                    textNode(
                        anchorX = 100f,
                        anchorY = 40f,
                        run(content = content, style = style(anchor = TextAnchor.END)),
                    ),
                measurer = measurer(),
            )

        val startShift = start.chunks.single().anchorShift
        val middleShift = middle.chunks.single().anchorShift
        val endShift = end.chunks.single().anchorShift

        assertClose(expected = 0f, actual = startShift, message = "START does not shift")
        assertTrue(actual = middleShift < 0f, message = "MIDDLE shifts left of the anchor; got $middleShift")
        assertTrue(actual = endShift < 0f, message = "END shifts left of the anchor; got $endShift")
        // The whole-chunk width is identical across the three (same text);
        // the fold is START 0 / MIDDLE -w/2 / END -w, so end == 2*middle.
        assertClose(expected = 2f * middleShift, actual = endShift, message = "END shift is twice the MIDDLE shift")
    }

    @Test
    fun `anchor comes from the first run's style, not the node-level textAnchor`() {
        // Node-level textAnchor is START but the run's own style says END:
        // the inline code reads first.run.style.textAnchor (plan §4.3), so
        // the END shift must apply.
        val node =
            textNode(
                anchorX = 100f,
                anchorY = 40f,
                run(content = "mmmm", style = style(anchor = TextAnchor.END)),
                nodeTextAnchor = TextAnchor.START,
            )

        val layout = layoutText(node = node, measurer = measurer())

        assertTrue(
            actual = layout.chunks.single().anchorShift < 0f,
            message = "the run-style END anchor wins over the node-level START; got ${layout.chunks.single().anchorShift}",
        )
    }

    @Test
    fun `an absolute x reset starts a new chunk anchored at that x`() {
        val node =
            textNode(
                anchorX = 10f,
                anchorY = 40f,
                run(content = "a"),
                run(content = "b", x = 150f),
            )

        val layout = layoutText(node = node, measurer = measurer())

        assertEquals(
            expected = 2,
            actual = layout.chunks.size,
            message = "the absolute x on run 2 opens a second chunk",
        )
        assertClose(
            expected = 10f,
            actual =
                layout.chunks[0]
                    .runs
                    .single()
                    .penX,
            message = "first chunk anchored at the node anchor",
        )
        assertClose(
            expected = 150f,
            actual =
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
                anchorX = 10f,
                anchorY = 40f,
                run(content = "a"),
                run(content = "b", dx = 5f),
            )

        val layout = layoutText(node = node, measurer = measurer())

        assertEquals(
            expected = 1,
            actual = layout.chunks.size,
            message = "dx (no absolute x) keeps both runs in one chunk",
        )
        val runs = layout.chunks.single().runs
        assertEquals(expected = 2, actual = runs.size, message = "both runs placed in the chunk")
        assertClose(expected = 10f, actual = runs[0].penX, message = "first run at the anchor")
        // run 2 pen = anchor + run1.width + dx; strictly right of run 1.
        assertTrue(
            actual = runs[1].penX > runs[0].penX,
            message = "the pen advances; got ${runs[0].penX} then ${runs[1].penX}",
        )
        assertClose(
            expected = runs[0].penX + runs[0].advance + 5f,
            actual = runs[1].penX,
            message = "run 2 pen = run1 origin + run1 width + dx",
        )
    }

    @Test
    fun `a line break after a run does not take back its advance`() {
        val runs =
            layoutText(
                node =
                    textNode(
                        anchorX = 10f,
                        anchorY = 40f,
                        run(content = "Hxg"),
                        run(content = "Hxg\n"),
                        run(content = "a"),
                    ),
                measurer = measurer(),
            ).chunks
                .single()
                .runs

        assertClose(
            expected = runs[0].advance,
            actual = runs[1].advance,
            message = "the break adds no width and removes none",
        )
        assertClose(
            expected = runs[1].penX + runs[1].advance,
            actual = runs[2].penX,
            message = "the next run starts after the text",
        )
    }

    @Test
    fun `eight texts in one style keep their layouts from draw to draw`() {
        assertLayoutsKept(texts = List(size = 8) { run(content = "Text $it") })
    }

    @Test
    fun `eight texts in eight styles keep their layouts from draw to draw`() {
        assertLayoutsKept(texts = List(size = 8) { run(content = "Text $it", style = style(fontSize = 20f + it)) })
    }

    @Test
    fun `penY is the baseline and the line starts above it`() {
        val node = textNode(anchorX = 10f, anchorY = 40f, run(content = "Hxg"))

        val placed =
            layoutText(node = node, measurer = measurer())
                .chunks
                .single()
                .runs
                .single()

        assertClose(expected = 40f, actual = placed.penY, message = "penY is the SVG baseline y")
        assertTrue(actual = placed.line.ascent > 0f, message = "the measured ascent is positive")
    }

    @Test
    fun `a fill-none run is still laid out with a position (the skip is a draw concern)`() {
        val node =
            textNode(anchorX = 10f, anchorY = 40f, run(content = "ghost", style = style(fill = ResolvedPaint.None)))

        val layout = layoutText(node = node, measurer = measurer())

        assertEquals(expected = 1, actual = layout.chunks.size, message = "a paintless run is still placed")
        val placed =
            layout.chunks
                .single()
                .runs
                .single()
        assertClose(
            expected = 10f,
            actual = placed.penX,
            message = "the run has a pen position even though it will not be painted",
        )
        assertEquals(
            expected = ResolvedPaint.None,
            actual = placed.run.style.fill,
            message = "layout keeps the missing fill; the skip happens at draw time",
        )
    }

    /** Asserts [actual] is within [epsilon] of [expected]; render module cannot import core testutil. */
    private fun assertLayoutsKept(texts: List<ResolvedTextRun>) {
        val measurer = measurer()
        val first = drawnParagraphs(texts = texts, measurer = measurer)
        val second = drawnParagraphs(texts = texts, measurer = measurer)
        val laidOutAgain = texts.indices.filter { first[it] !== second[it] }
        assertTrue(actual = laidOutAgain.isEmpty(), message = "texts laid out again at the second draw: $laidOutAgain")
    }

    /** What a draw of [texts], each an element of its own, takes from the shared measurer. */
    private fun drawnParagraphs(
        texts: List<ResolvedTextRun>,
        measurer: LineMeasurer,
    ): List<MultiParagraph> =
        texts.map { text ->
            layoutText(node = textNode(anchorX = 10f, anchorY = 40f, text), measurer = measurer)
                .chunks
                .single()
                .runs
                .single()
                .line.layout.multiParagraph
        }

    private fun assertClose(
        expected: Float,
        actual: Float,
        epsilon: Float = 1e-3f,
        message: String = "",
    ) {
        assertTrue(
            actual = abs(x = expected - actual) <= epsilon,
            message = "$message expected=$expected actual=$actual (epsilon=$epsilon)",
        )
    }

    private fun style(
        anchor: TextAnchor = TextAnchor.START,
        fill: ResolvedPaint = ResolvedPaint.Solid(color = black),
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
    ): ResolvedTextRun = ResolvedTextRun(content = content, x = x, y = y, dx = dx, dy = dy, style = style)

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
            anchor = Point(x = anchorX, y = anchorY),
            runs = persistentListOf(*runs),
            textAnchor = nodeTextAnchor,
            // Glyph-less estimate placeholder: these tests assert chunk/pen
            // layout, which does not depend on localBounds. A degenerate rect
            // at the anchor stands in for the projector's core estimate.
            localBounds = Rect(x = anchorX, y = anchorY, width = 0f, height = 0f),
            opacity = opacity,
        )

    private fun measurer() = LineMeasurer(measurer = platformTextMeasurer().let(block = ::assertNotNull))
}
