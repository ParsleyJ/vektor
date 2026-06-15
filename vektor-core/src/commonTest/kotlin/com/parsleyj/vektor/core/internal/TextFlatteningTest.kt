package com.parsleyj.vektor.core.internal

import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.FontStyle
import com.parsleyj.vektor.core.NodeId
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Point
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.ResolvedTextRun
import com.parsleyj.vektor.core.ResolvedTextStyle
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgTextRun
import com.parsleyj.vektor.core.TextAnchor
import com.parsleyj.vektor.core.TextLike
import com.parsleyj.vektor.core.testutil.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Unit contracts for the pure tspan-tree flattening and the glyph-less
 * bounds estimate now owned by [TextFlattening] (issue #27 split). These
 * pin the collaborator directly — feeding it raw `SvgTextRun`s + a root
 * [Style] — independently of the `BasicShapesProjectGeometry` dispatch
 * that the existing `TextModelTest` drives end-to-end.
 *
 * RED until issue #27 GREEN moves the `flattenRuns`/`foldRunStyle`/
 * `resolvedTextStyle`/`estimatedTextBounds` bodies out of
 * `ProjectGeometry.kt` (the stubs throw `NotImplementedError`).
 */
class TextFlatteningTest {
    // ---- flatten: empty runs ---------------------------------------------------

    @Test
    fun `flatten drops empty text runs and yields nothing for content-free text`() {
        val runs =
            persistentListOf(
                SvgTextRun.Text(""),
                SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text(""))),
            )
        assertEquals(emptyList(), TextFlattening.flatten(runs, Style.INITIAL))
    }

    @Test
    fun `flatten keeps non-empty runs in document order`() {
        val runs =
            persistentListOf(
                SvgTextRun.Text("Hello "),
                SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text("world"))),
            )
        val out = TextFlattening.flatten(runs, Style.INITIAL)
        assertEquals(listOf("Hello ", "world"), out.map(ResolvedTextRun::content))
    }

    // ---- flatten: pen-control attach + reset -----------------------------------

    @Test
    fun `tspan x and y and dx and dy attach to the chains first emitted run and reset after`() {
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    x = 5f,
                    y = 6f,
                    dx = 2f,
                    dy = 3f,
                    runs =
                        persistentListOf(
                            SvgTextRun.Text("A"),
                            SvgTextRun.Text("B"),
                        ),
                ),
            )
        val out = TextFlattening.flatten(runs, Style.INITIAL)
        assertEquals(2, out.size)

        // The pen controls attach to the FIRST emitted character.
        assertEquals("A", out[0].content)
        assertEquals(5f, out[0].x)
        assertEquals(6f, out[0].y)
        assertEquals(2f, out[0].dx)
        assertEquals(3f, out[0].dy)

        // ...and reset on the next run (absolute resets clear, relative
        // shifts return to zero).
        assertEquals("B", out[1].content)
        assertNull(out[1].x)
        assertNull(out[1].y)
        assertEquals(0f, out[1].dx)
        assertEquals(0f, out[1].dy)
    }

    // ---- flatten: per-field style layering -------------------------------------

    @Test
    fun `foldRunStyle layers the tspan style over the parent per field`() {
        // Parent sets a distinctive non-initial font context; the tspan
        // overrides ONLY fontStyle, so the rest must come from the parent.
        val parent =
            Style(
                fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
                fontFamily = "Arial",
                fontSize = 24f,
                fontWeight = 700,
                fontStyle = FontStyle.NORMAL,
                textAnchor = TextAnchor.MIDDLE,
            )
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(fontStyle = FontStyle.ITALIC),
                    runs = persistentListOf(SvgTextRun.Text("x")),
                ),
            )
        val resolved: ResolvedTextStyle = TextFlattening.flatten(runs, parent).single().style

        // Overridden field comes from the tspan.
        assertEquals(FontStyle.ITALIC, resolved.fontStyle)
        // Unset-on-tspan fields fall through to the parent.
        assertEquals("Arial", resolved.fontFamily)
        assertEquals(24f, resolved.fontSize)
        assertEquals(700, resolved.fontWeight)
        assertEquals(TextAnchor.MIDDLE, resolved.textAnchor)
        // Fill folds the parent's red through (fillOpacity = 1 here).
        assertEquals(Color.Resolved(1f, 0f, 0f, 1f), resolved.fill)
    }

    // ---- estimatedBounds -------------------------------------------------------

    @Test
    fun `estimatedBounds is the generous glyph-less box anchored at the pen origin`() {
        // Two runs: maxFont = 10, width = "ab"(2)*10 + "c"(1)*20 + |dx|(4) = 44.
        val text =
            TextLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                anchor = Point(100f, 50f),
                runs =
                    persistentListOf(
                        ResolvedTextRun(content = "ab", style = textStyle(fontSize = 10f)),
                        ResolvedTextRun(content = "c", dx = 4f, style = textStyle(fontSize = 20f)),
                    ),
                textAnchor = TextAnchor.START,
            )
        val b: Rect = TextFlattening.estimatedBounds(text)
        // Rect(anchor.x - width, anchor.y - 2*maxFont, 2*width, 4*maxFont).
        assertCloseTo(100f - 44f, b.x)
        assertCloseTo(50f - 2f * 20f, b.y)
        assertCloseTo(2f * 44f, b.width)
        assertCloseTo(4f * 20f, b.height)
    }
}

private fun textStyle(fontSize: Float): ResolvedTextStyle =
    ResolvedTextStyle(
        fontFamily = null,
        fontSize = fontSize,
        fontWeight = 400,
        fontStyle = FontStyle.NORMAL,
        textAnchor = TextAnchor.START,
        fill = Color.Resolved(0f, 0f, 0f, 1f),
    )
