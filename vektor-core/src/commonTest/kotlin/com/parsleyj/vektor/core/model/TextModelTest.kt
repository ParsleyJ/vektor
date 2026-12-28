package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The `<text>`/`<tspan>` model — DSL, text-property
 * inheritance through the cascade, and the projection flattening that
 * lowers the tspan tree into ordered [ResolvedTextRun]s.
 */
class TextModelTest {
    private val cascade = InheritingCascadeStyle()
    private val pg = BasicShapesProjectGeometry()
    private val green = Color.Resolved(0f, 0.5f, 0f, 1f)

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
        val t = assertIs<SvgText>(doc.root.children.single())
        assertEquals(10f, t.x)
        assertEquals(2, t.runs.size)
        assertEquals("Hello ", assertIs<SvgTextRun.Text>(t.runs[0]).content)
        val span = assertIs<SvgTextRun.Tspan>(t.runs[1])
        assertEquals(2f, span.dx)
        assertEquals(FontStyle.ITALIC, span.style.fontStyle)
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
        val out = cascade(doc, NoopIssueSink)
        val g = assertIs<SvgG>(out.root.children.single())
        val t = assertIs<SvgText>(g.children.single())
        assertEquals("Arial", t.style.fontFamily)
        assertEquals(24f, t.style.fontSize)
        assertEquals(700, t.style.fontWeight)
    }

    @Test
    fun `text style fields resolve to initials at the root`() {
        val doc =
            Build.document {
                svg(viewBox = null) { text(x = 0f, y = 0f) { +"hi" } }
            }
        val t = assertIs<SvgText>(cascade(doc, NoopIssueSink).root.children.single())
        assertEquals(16f, t.style.fontSize)
        assertEquals(400, t.style.fontWeight)
        assertEquals(FontStyle.NORMAL, t.style.fontStyle)
        assertEquals(TextAnchor.START, t.style.textAnchor)
        assertNull(t.style.fontFamily, "the UA default face stays null")
    }

    // ---- projection flattening ----------------------------------------------------

    @Test
    fun `tspan tree flattens in document order with folded styles`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 5f, y = 9f, style = Style(fontSize = 20f, fill = Paint.Solid(TestColors.RED))) {
                        +"a"
                        tspan(style = Style(fontStyle = FontStyle.ITALIC, fill = Paint.Solid(green))) {
                            +"b"
                            tspan(style = Style(fontWeight = 700)) { +"c" }
                        }
                        +"d"
                    }
                }
            }
        val t = projectText(doc)
        assertEquals(Point(5f, 9f), t.anchor)
        assertEquals(listOf("a", "b", "c", "d"), t.runs.map { it.content })
        // "a": element style only.
        assertEquals(20f, t.runs[0].style.fontSize)
        assertEquals(ResolvedPaint.Solid(TestColors.RED), t.runs[0].style.fill)
        assertEquals(FontStyle.NORMAL, t.runs[0].style.fontStyle)
        // "b": italic + green from the tspan; size still 20.
        assertEquals(FontStyle.ITALIC, t.runs[1].style.fontStyle)
        assertEquals(ResolvedPaint.Solid(green), t.runs[1].style.fill)
        assertEquals(20f, t.runs[1].style.fontSize)
        // "c": bold from the inner tspan, italic + green still folded.
        assertEquals(700, t.runs[2].style.fontWeight)
        assertEquals(FontStyle.ITALIC, t.runs[2].style.fontStyle)
        assertEquals(ResolvedPaint.Solid(green), t.runs[2].style.fill)
        // "d": back to the element style.
        assertEquals(ResolvedPaint.Solid(TestColors.RED), t.runs[3].style.fill)
        assertEquals(400, t.runs[3].style.fontWeight)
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
        val t = projectText(doc)
        assertEquals(4, t.runs.size)
        assertNull(t.runs[0].x)
        assertEquals(0f, t.runs[0].dx)
        // "b" consumes the tspan's absolute x and dy...
        assertEquals(50f, t.runs[1].x.let { checkNotNull(it) })
        assertEquals(4f, t.runs[1].dy)
        // ..."c" follows the pen with no controls of its own.
        assertNull(t.runs[2].x)
        assertEquals(0f, t.runs[2].dx)
        // nested dx values ACCUMULATE onto "d".
        assertEquals(5f, t.runs[3].dx)
    }

    @Test
    fun `fill none and a reference to nothing are not painted`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style(fill = Paint.None)) {
                        +"ghost"
                        tspan(style = Style(fill = Paint.Ref("someGradient"))) { +"ref" }
                    }
                }
            }
        val t = projectText(doc)
        assertEquals(ResolvedPaint.None, t.runs[0].style.fill)
        assertEquals(ResolvedPaint.None, t.runs[1].style.fill)
    }

    @Test
    fun `currentColor text fill resolves where the text paints`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(color = green)) {
                    text(x = 0f, y = 0f, style = Style(fill = Paint.CurrentColor)) { +"hi" }
                }
            }
        val t = projectText(doc)
        assertEquals(
            ResolvedPaint.Solid(green),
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
        val root = assertIs<Container>(pg(cascade(doc, NoopIssueSink), null, NoopIssueSink).single())
        assertEquals(1, root.children.size)
        assertIs<PathLike>(root.children.single())
    }

    @Test
    fun `text-anchor rides on the TextLike`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style(textAnchor = TextAnchor.MIDDLE)) { +"hi" }
                }
            }
        assertEquals(TextAnchor.MIDDLE, projectText(doc).textAnchor)
        assertTrue(
            projectText(doc)
                .runs
                .single()
                .style.textAnchor == TextAnchor.MIDDLE,
        )
    }

    private fun projectText(doc: SvgDocument): TextLike {
        val cascaded = cascade(doc, NoopIssueSink)
        val root = assertIs<Container>(pg(cascaded, null, NoopIssueSink).single())
        return assertIs<TextLike>(root.children.single())
    }
}
