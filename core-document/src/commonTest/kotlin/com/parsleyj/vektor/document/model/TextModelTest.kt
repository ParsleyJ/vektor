package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * The `<text>`/`<tspan>` model — DSL, text-property
 * inheritance through the cascade, and the projection flattening that
 * lowers the tspan tree into ordered [ResolvedTextRun]s.
 */
class TextModelTest {
    private val cascade = InheritingCascadeStyle()
    private val pg = BasicShapesProjectGeometry()
    private val green = Color.Resolved(r = 0f, g = 0.5f, b = 0f, a = 1f)

    // ---- DSL -------------------------------------------------------------------

    @Test
    fun `dsl builds text with literal and tspan runs`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 10f, y = 20f) {
                        +"Hello "
                        tspan(dx = 2f, style = Style(fontStyle = FontStyle.ITALIC)) { +"world" }
                    }
                }
            }
        val t = assertIs<SvgText>(value = doc.root.children.single())
        assertEquals(expected = 10f, actual = t.x)
        assertEquals(expected = 2, actual = t.runs.size)
        assertEquals(expected = "Hello ", actual = assertIs<SvgTextRun.Text>(value = t.runs[0]).content)
        val span = assertIs<SvgTextRun.Tspan>(value = t.runs[1])
        assertEquals(expected = 2f, actual = span.dx)
        assertEquals(expected = FontStyle.ITALIC, actual = span.style.fontStyle)
    }

    // ---- cascade ----------------------------------------------------------------

    @Test
    fun `text properties inherit from ancestor groups`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(fontFamily = "Arial", fontSize = 24f, fontWeight = 700)) {
                        text(x = 0f, y = 0f) { +"hi" }
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val g = assertIs<SvgG>(value = out.root.children.single())
        val t = assertIs<SvgText>(value = g.children.single())
        assertEquals(expected = "Arial", actual = t.style.fontFamily)
        assertEquals(expected = 24f, actual = t.style.fontSize)
        assertEquals(expected = 700, actual = t.style.fontWeight)
    }

    @Test
    fun `text style fields resolve to initials at the root`() {
        val doc =
            Build.document {
                svg(viewBox = null) { text(x = 0f, y = 0f) { +"hi" } }
            }
        val t = assertIs<SvgText>(value = cascade(doc = doc, onIssue = NoopIssueSink).root.children.single())
        assertEquals(expected = 16f, actual = t.style.fontSize)
        assertEquals(expected = 400, actual = t.style.fontWeight)
        assertEquals(expected = FontStyle.NORMAL, actual = t.style.fontStyle)
        assertEquals(expected = TextAnchor.START, actual = t.style.textAnchor)
        assertNull(actual = t.style.fontFamily, message = "the UA default face stays null")
    }

    // ---- projection flattening ----------------------------------------------------

    @Test
    fun `tspan tree flattens in document order with folded styles`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 5f, y = 9f, style = Style(fontSize = 20f, fill = Paint.Solid(color = TestColors.RED))) {
                        +"a"
                        tspan(style = Style(fontStyle = FontStyle.ITALIC, fill = Paint.Solid(color = green))) {
                            +"b"
                            tspan(style = Style(fontWeight = 700)) { +"c" }
                        }
                        +"d"
                    }
                }
            }
        val t = projectText(doc = doc)
        assertEquals(expected = Point(x = 5f, y = 9f), actual = t.anchor)
        assertEquals(expected = listOf("a", "b", "c", "d"), actual = t.runs.map { it.content })
        // "a": element style only.
        assertEquals(expected = 20f, actual = t.runs[0].style.fontSize)
        assertEquals(expected = ResolvedPaint.Solid(color = TestColors.RED), actual = t.runs[0].style.fill)
        assertEquals(expected = FontStyle.NORMAL, actual = t.runs[0].style.fontStyle)
        // "b": italic + green from the tspan; size still 20.
        assertEquals(expected = FontStyle.ITALIC, actual = t.runs[1].style.fontStyle)
        assertEquals(expected = ResolvedPaint.Solid(color = green), actual = t.runs[1].style.fill)
        assertEquals(expected = 20f, actual = t.runs[1].style.fontSize)
        // "c": bold from the inner tspan, italic + green still folded.
        assertEquals(expected = 700, actual = t.runs[2].style.fontWeight)
        assertEquals(expected = FontStyle.ITALIC, actual = t.runs[2].style.fontStyle)
        assertEquals(expected = ResolvedPaint.Solid(color = green), actual = t.runs[2].style.fill)
        // "d": back to the element style.
        assertEquals(expected = ResolvedPaint.Solid(color = TestColors.RED), actual = t.runs[3].style.fill)
        assertEquals(expected = 400, actual = t.runs[3].style.fontWeight)
    }

    @Test
    fun `tspan pen controls attach to the first run inside`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f) {
                        +"a"
                        tspan(x = 50f, dy = 4f) {
                            +"b"
                            +"c"
                        }
                        tspan(dx = 3f) { tspan(dx = 2f) { +"d" } }
                    }
                }
            }
        val t = projectText(doc = doc)
        assertEquals(expected = 4, actual = t.runs.size)
        assertNull(actual = t.runs[0].x)
        assertEquals(expected = 0f, actual = t.runs[0].dx)
        // "b" consumes the tspan's absolute x and dy...
        assertEquals(expected = 50f, actual = t.runs[1].x.let { checkNotNull(value = it) })
        assertEquals(expected = 4f, actual = t.runs[1].dy)
        // ..."c" follows the pen with no controls of its own.
        assertNull(actual = t.runs[2].x)
        assertEquals(expected = 0f, actual = t.runs[2].dx)
        // nested dx values ACCUMULATE onto "d".
        assertEquals(expected = 5f, actual = t.runs[3].dx)
    }

    @Test
    fun `fill none and a reference to nothing are not painted`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style(fill = Paint.None)) {
                        +"ghost"
                        tspan(style = Style(fill = Paint.Ref(id = "someGradient"))) { +"ref" }
                    }
                }
            }
        val t = projectText(doc = doc)
        assertEquals(expected = ResolvedPaint.None, actual = t.runs[0].style.fill)
        assertEquals(expected = ResolvedPaint.None, actual = t.runs[1].style.fill)
    }

    @Test
    fun `currentColor text fill resolves where the text paints`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(color = green)) {
                    text(x = 0f, y = 0f, style = Style(fill = Paint.CurrentColor)) { +"hi" }
                }
            }
        val t = projectText(doc = doc)
        assertEquals(
            expected = ResolvedPaint.Solid(color = green),
            actual =
                t.runs
                    .single()
                    .style.fill,
        )
    }

    @Test
    fun `text without content projects to nothing`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f)
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val root =
            assertIs<Container>(
                value =
                    pg(
                        doc = cascade(doc = doc, onIssue = NoopIssueSink),
                        viewport = null,
                        onIssue = NoopIssueSink,
                    ).single(),
            )
        assertEquals(expected = 1, actual = root.children.size)
        assertIs<PathLike>(value = root.children.single())
    }

    @Test
    fun `text-anchor rides on the TextLike`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style(textAnchor = TextAnchor.MIDDLE)) { +"hi" }
                }
            }
        assertEquals(expected = TextAnchor.MIDDLE, actual = projectText(doc = doc).textAnchor)
        assertTrue(
            actual =
                projectText(doc = doc)
                    .runs
                    .single()
                    .style.textAnchor == TextAnchor.MIDDLE,
        )
    }

    private fun projectText(doc: SvgDocument): TextLike {
        val cascaded = cascade(doc = doc, onIssue = NoopIssueSink)
        val root = assertIs<Container>(value = pg(doc = cascaded, viewport = null, onIssue = NoopIssueSink).single())
        return assertIs<TextLike>(value = root.children.single())
    }
}
