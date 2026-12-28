package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.projection.internal.domain.TextFlattening
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.testsupport.assertRectCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit contracts for the pure tspan-tree flattening and the glyph-less
 * bounds estimate now owned by [TextFlattening]. These
 * pin the collaborator directly — feeding it raw `SvgTextRun`s + a root
 * [Style] — independently of the `BasicShapesProjectGeometry` dispatch
 * that the existing `TextModelTest` drives end-to-end.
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
        assertEquals(emptyList(), TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink))
    }

    @Test
    fun `flatten keeps non-empty runs in document order`() {
        val runs =
            persistentListOf(
                SvgTextRun.Text("Hello "),
                SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text("world"))),
            )
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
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
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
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
        val resolved: ResolvedTextStyle = TextFlattening.flatten(runs, parent, SvgDocument.placeholder(), NoopIssueSink).single().style

        // Overridden field comes from the tspan.
        assertEquals(FontStyle.ITALIC, resolved.fontStyle)
        // Unset-on-tspan fields fall through to the parent.
        assertEquals("Arial", resolved.fontFamily)
        assertEquals(24f, resolved.fontSize)
        assertEquals(700, resolved.fontWeight)
        assertEquals(TextAnchor.MIDDLE, resolved.textAnchor)
        // Fill folds the parent's red through (fillOpacity = 1 here).
        assertEquals(ResolvedPaint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), resolved.fill)
    }

    // ---- estimatedTextBounds -------------------------------------------------------

    @Test
    fun `estimatedTextBounds gives a layer box to both sides of the anchor and a box of the letters`() {
        // Two runs: the largest font is 20, the length is "ab"(2)*10 + "c"(1)*20 + |dx|(4) = 44.
        val anchor = Point(100f, 50f)
        val runs =
            persistentListOf(
                ResolvedTextRun(content = "ab", style = textStyle(fontSize = 10f)),
                ResolvedTextRun(content = "c", dx = 4f, style = textStyle(fontSize = 20f)),
            )
        val bounds = estimatedTextBounds(anchor, runs)
        // The length and two of the largest font to each side, and as much above and below the baseline.
        assertRectCloseTo(Rect(100f - 44f - 40f, 50f - 40f, 2f * (44f + 40f), 2f * 40f), bounds.layer)
        assertRectCloseTo(Rect(100f, 50f - 20f, 44f, 20f + 6f), bounds.geometry.let(::assertNotNull))
    }

    @Test
    fun `path bounds include spacing reach for rotated and unrotated glyphs`() {
        val path = PathData(persistentListOf(PathCommand.MoveTo(200f, 100f), PathCommand.LineTo(210f, 100f)))
        val placement = TextPathPlacement(path, Affine.identity(), Length(0f, LengthUnit.USER))
        for (rotation in listOf(null, 90f)) {
            val style = textStyle(fontSize = 20f).copy(letterSpacing = 200f, wordSpacing = 80f)
            val run = ResolvedTextRun(content = "F", style = style, textPath = placement, rotate = rotation)
            val bounds = estimatedTextBounds(Point(0f, 0f), listOf(run))
            assertTrue(bounds.geometry.let(::assertNotNull).x <= -80f, "${bounds.geometry}")
        }
    }

    @Test
    fun `rotated path text bounds cover an em box turned about its start`() {
        val path = PathData(persistentListOf(PathCommand.MoveTo(100f, 50f), PathCommand.LineTo(200f, 50f)))
        val placement = TextPathPlacement(path, Affine.identity(), Length(0f, LengthUnit.USER))
        val run = ResolvedTextRun(content = "M", style = textStyle(fontSize = 10f), textPath = placement, rotate = 45f)
        val bounds = estimatedTextBounds(Point(100f, 50f), listOf(run))
        val geometry = bounds.geometry.let(::assertNotNull)

        // A 10 by 10 em box turned 45 degrees reaches 10*sqrt(2) below the path.
        assertTrue(geometry.bottom >= 64.14f, "$geometry")
        assertTrue(bounds.layer.bottom >= 80f, "${bounds.layer}")

        val zero = estimatedTextBounds(Point(100f, 50f), listOf(run.copy(rotate = 0f)))
        val absent = estimatedTextBounds(Point(100f, 50f), listOf(run.copy(rotate = null)))
        assertEquals(absent, zero)

        val offset = estimatedTextBounds(Point(100f, 50f), listOf(run.copy(dy = 7f)))
        assertTrue(offset.geometry.let(::assertNotNull).bottom >= 71.14f, "${offset.geometry}")
        assertTrue(offset.layer.bottom >= 87f, "${offset.layer}")
    }
}

private fun textStyle(fontSize: Float): ResolvedTextStyle =
    ResolvedTextStyle(
        fontFamily = null,
        fontSize = fontSize,
        fontWeight = 400,
        fontStyle = FontStyle.NORMAL,
        textAnchor = TextAnchor.START,
        fill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
    )
