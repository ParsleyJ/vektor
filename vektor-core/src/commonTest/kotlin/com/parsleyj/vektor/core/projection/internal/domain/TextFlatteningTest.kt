package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextPathPlacement
import com.parsleyj.vektor.core.projection.internal.domain.TextFlattening
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.scene.projection.internal.domain.estimatedTextBounds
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
                SvgTextRun.Text(content = ""),
                SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text(content = ""))),
            )
        assertEquals(
            expected = emptyList(),
            actual =
                TextFlattening.flatten(
                    runs = runs,
                    rootStyle = Style.INITIAL,
                    doc = SvgDocument.placeholder(),
                    onIssue = NoopIssueSink,
                ),
        )
    }

    @Test
    fun `flatten keeps non-empty runs in document order`() {
        val runs =
            persistentListOf(
                SvgTextRun.Text(content = "Hello "),
                SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text(content = "world"))),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = listOf("Hello ", "world"), actual = out.map(transform = ResolvedTextRun::content))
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
                            SvgTextRun.Text(content = "A"),
                            SvgTextRun.Text(content = "B"),
                        ),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 2, actual = out.size)

        // The pen controls attach to the FIRST emitted character.
        assertEquals(expected = "A", actual = out[0].content)
        assertEquals(expected = 5f, actual = out[0].x)
        assertEquals(expected = 6f, actual = out[0].y)
        assertEquals(expected = 2f, actual = out[0].dx)
        assertEquals(expected = 3f, actual = out[0].dy)

        // ...and reset on the next run (absolute resets clear, relative
        // shifts return to zero).
        assertEquals(expected = "B", actual = out[1].content)
        assertNull(actual = out[1].x)
        assertNull(actual = out[1].y)
        assertEquals(expected = 0f, actual = out[1].dx)
        assertEquals(expected = 0f, actual = out[1].dy)
    }

    // ---- flatten: per-field style layering -------------------------------------

    @Test
    fun `foldRunStyle layers the tspan style over the parent per field`() {
        // Parent sets a distinctive non-initial font context; the tspan
        // overrides ONLY fontStyle, so the rest must come from the parent.
        val parent =
            Style(
                fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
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
                    runs = persistentListOf(SvgTextRun.Text(content = "x")),
                ),
            )
        val resolved: ResolvedTextStyle =
            TextFlattening
                .flatten(
                    runs = runs,
                    rootStyle = parent,
                    doc = SvgDocument.placeholder(),
                    onIssue = NoopIssueSink,
                ).single()
                .style

        // Overridden field comes from the tspan.
        assertEquals(expected = FontStyle.ITALIC, actual = resolved.fontStyle)
        // Unset-on-tspan fields fall through to the parent.
        assertEquals(expected = "Arial", actual = resolved.fontFamily)
        assertEquals(expected = 24f, actual = resolved.fontSize)
        assertEquals(expected = 700, actual = resolved.fontWeight)
        assertEquals(expected = TextAnchor.MIDDLE, actual = resolved.textAnchor)
        // Fill folds the parent's red through (fillOpacity = 1 here).
        assertEquals(
            expected = ResolvedPaint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
            actual = resolved.fill,
        )
    }

    // ---- estimatedTextBounds -------------------------------------------------------

    @Test
    fun `word spacing does not enlarge path geometry`() {
        val path =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 100f, y = 100f),
                        PathCommand.LineTo(x = 300f, y = 100f),
                    ),
            )
        val placement =
            TextPathPlacement(
                path = path,
                pathTransform = Affine.identity(),
                startOffset = Length(value = 0f, unit = LengthUnit.USER),
            )
        val run = ResolvedTextRun(content = "Ab cd", style = textStyle(fontSize = 20f), textPath = placement)
        val plain = estimatedTextBounds(anchor = Point(x = 0f, y = 0f), runs = listOf(element = run))
        val spaced =
            estimatedTextBounds(
                anchor = Point(x = 0f, y = 0f),
                runs = listOf(element = run.copy(style = run.style.copy(wordSpacing = 60f))),
            )
        assertEquals(expected = plain.geometry, actual = spaced.geometry)
    }

    @Test
    fun `estimatedTextBounds gives a layer box to both sides of the anchor and a box of the letters`() {
        // Two runs: the largest font is 20, the length is "ab"(2)*10 + "c"(1)*20 + |dx|(4) = 44.
        val anchor = Point(x = 100f, y = 50f)
        val runs =
            persistentListOf(
                ResolvedTextRun(content = "ab", style = textStyle(fontSize = 10f)),
                ResolvedTextRun(content = "c", dx = 4f, style = textStyle(fontSize = 20f)),
            )
        val bounds = estimatedTextBounds(anchor = anchor, runs = runs)
        // The length and two of the largest font to each side, and as much above and below the baseline.
        assertRectCloseTo(
            expected =
                Rect(
                    x = 100f - 44f - 40f,
                    y = 50f - 40f,
                    width = 2f * (44f + 40f),
                    height =
                        2f * 40f,
                ),
            actual = bounds.layer,
        )
        assertRectCloseTo(
            expected = Rect(x = 100f, y = 50f - 20f, width = 44f, height = 20f + 6f),
            actual = bounds.geometry.let(block = ::assertNotNull),
        )
    }

    @Test
    fun `rotated path text bounds cover an em box turned about its start`() {
        val path =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 100f, y = 50f),
                        PathCommand.LineTo(x = 200f, y = 50f),
                    ),
            )
        val placement =
            TextPathPlacement(
                path = path,
                pathTransform = Affine.identity(),
                startOffset = Length(value = 0f, unit = LengthUnit.USER),
            )
        val run = ResolvedTextRun(content = "M", style = textStyle(fontSize = 10f), textPath = placement, rotate = 45f)
        val bounds = estimatedTextBounds(anchor = Point(x = 100f, y = 50f), runs = listOf(element = run))
        val geometry = bounds.geometry.let(block = ::assertNotNull)

        // A 10 by 10 em box turned 45 degrees reaches 10*sqrt(2) below the path.
        assertTrue(actual = geometry.bottom >= 64.14f, message = "$geometry")
        assertTrue(actual = bounds.layer.bottom >= 80f, message = "${bounds.layer}")

        val zero =
            estimatedTextBounds(anchor = Point(x = 100f, y = 50f), runs = listOf(element = run.copy(rotate = 0f)))
        val absent =
            estimatedTextBounds(anchor = Point(x = 100f, y = 50f), runs = listOf(element = run.copy(rotate = null)))
        assertEquals(expected = absent, actual = zero)

        val offset = estimatedTextBounds(anchor = Point(x = 100f, y = 50f), runs = listOf(element = run.copy(dy = 7f)))
        assertTrue(
            actual = offset.geometry.let(block = ::assertNotNull).bottom >= 71.14f,
            message = "${offset.geometry}",
        )
        assertTrue(actual = offset.layer.bottom >= 87f, message = "${offset.layer}")
    }
}

private fun textStyle(fontSize: Float): ResolvedTextStyle =
    ResolvedTextStyle(
        fontFamily = null,
        fontSize = fontSize,
        fontWeight = 400,
        fontStyle = FontStyle.NORMAL,
        textAnchor = TextAnchor.START,
        fill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
    )
