package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.TextScope
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asTextLike
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/** What fills and outlines the runs of a text, and the box that a gradient on it spans. */
class TextPaintProjectionTest {
    @Test
    fun `a gradient spans the box of the whole text in every run`() {
        val text =
            projectText(style = Style(fontSize = 10f, fill = Paint.Ref(id = "g"))) {
                +"ab"
                tspan(style = Style(fontWeight = 700)) { +"cd" }
            }

        val box = assertNotNull(actual = text.geometryBox)
        val fills = text.runs.map { assertIs<ResolvedPaint.Linear>(value = it.style.fill).transform }

        assertEquals(
            expected =
                List(size = 2) {
                    Affine(a = box.width, b = 0f, c = 0f, d = box.height, e = box.x, f = box.y)
                },
            actual = fills,
        )
    }

    @Test
    fun `the parts of a text inherit its outline`() {
        val outline =
            Style(
                stroke = Paint.Solid(color = TestColors.RED),
                strokeWidth = 3f,
                strokeOpacity = 0.5f,
                strokeDashArray = persistentListOf(1f, 2f),
                paintOrder = persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            )
        val text =
            projectText(style = outline) {
                +"a"
                tspan(style = Style(strokeWidth = 1f)) { +"b" }
                tspan(style = Style(stroke = Paint.None)) { +"c" }
            }

        val strokes = text.runs.map { it.style.stroke }
        assertEquals(expected = listOf(3f, 1f, null), actual = strokes.map { it?.width })
        val inherited = assertNotNull(actual = strokes[1])
        assertEquals<ResolvedPaint>(
            expected = ResolvedPaint.Solid(color = TestColors.RED.copy(a = 0.5f)),
            actual = inherited.paint,
        )
        assertEquals<List<Float>>(expected = listOf(1f, 2f), actual = inherited.dashArray)
        assertEquals(
            expected = PaintOrderSlot.STROKE,
            actual =
                text.runs[1]
                    .style.paintOrder
                    .first(),
        )
    }

    /** @covers SVG11.11.2.01 */
    @Test
    fun `a paint server that is not there leaves the colour behind it`() {
        val fallback = Paint.Ref(id = "missing", fallback = Paint.Solid(color = TestColors.RED))
        val text = projectText(style = Style(fill = fallback, stroke = Paint.Ref(id = "missing"))) { +"a" }

        val style = text.runs.single().style
        assertEquals<ResolvedPaint>(expected = ResolvedPaint.Solid(color = TestColors.RED), actual = style.fill)
        assertNull(actual = style.stroke)
    }

    @Test
    fun `a paint server is read once for all parts that are painted alike`() {
        val messages = mutableListOf<String>()

        projectText(style = Style(fill = Paint.Ref(id = "missing")), onIssue = { messages += it.message }) {
            +"a"
            tspan(style = Style(fill = Paint.Solid(color = TestColors.RED))) { +"b" }
            tspan(style = Style(fontWeight = 700, letterSpacing = 2f)) { +"c" }
            +"d"
        }

        assertEquals(expected = 1, actual = messages.size, message = messages.toString())
    }

    @Test
    fun `the outline belongs to the layer box and not to the geometry box`() {
        val plain = projectText(style = Style(fontSize = 10f)) { +"abc" }
        val outlined =
            projectText(
                style = Style(fontSize = 10f, stroke = Paint.Solid(color = TestColors.RED), strokeWidth = 6f),
            ) { +"abc" }

        assertEquals(expected = plain.geometryBox, actual = outlined.geometryBox)
        // Half the width, as far as the miter limit of 4 lets a corner reach.
        assertEquals(expected = plain.localBounds.x - 12f, actual = outlined.localBounds.x)
        assertEquals(expected = plain.localBounds.bottom + 12f, actual = outlined.localBounds.bottom)
    }
}

private fun projectText(
    style: Style,
    onIssue: (SvgIssue) -> Unit = {},
    content: context(TextScope) () -> Unit,
): TextLike {
    val doc =
        Build.document {
            svg(viewBox = null) {
                defs {
                    linearGradient(id = "g") {
                        stop(offset = 0f, color = TestColors.RED)
                        stop(offset = 1f, color = TestColors.BLUE)
                    }
                }
                text(x = 5f, y = 50f, style = style, block = content)
            }
        }
    val root = VektorPipeline.renderTree(document = doc, onIssue = onIssue).single()
    return asTextLike(node = asContainer(node = root).children.single())
}
