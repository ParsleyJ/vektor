package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.TextScope
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asTextLike
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What fills and outlines the runs of a text, and the box that a gradient on it spans. */
class TextPaintProjectionTest {
    @Test
    fun `a gradient spans the box of the whole text in every run`() {
        val text =
            projectText(Style(fontSize = 10f, fill = Paint.Ref("g"))) {
                +"ab"
                tspan(style = Style(fontWeight = 700)) { +"cd" }
            }

        val box = assertNotNull(text.geometryBox)
        val fills = text.runs.map { assertIs<ResolvedPaint.Linear>(it.style.fill).transform }

        assertEquals(List(2) { Affine(a = box.width, b = 0f, c = 0f, d = box.height, e = box.x, f = box.y) }, fills)
    }

    @Test
    fun `the parts of a text inherit its outline`() {
        val outline =
            Style(
                stroke = Paint.Solid(TestColors.RED),
                strokeWidth = 3f,
                strokeOpacity = 0.5f,
                strokeDashArray = persistentListOf(1f, 2f),
                paintOrder = persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            )
        val text =
            projectText(outline) {
                +"a"
                tspan(style = Style(strokeWidth = 1f)) { +"b" }
                tspan(style = Style(stroke = Paint.None)) { +"c" }
            }

        val strokes = text.runs.map { it.style.stroke }
        assertEquals(listOf(3f, 1f, null), strokes.map { it?.width })
        val inherited = assertNotNull(strokes[1])
        assertEquals<ResolvedPaint>(ResolvedPaint.Solid(TestColors.RED.copy(a = 0.5f)), inherited.paint)
        assertEquals<List<Float>>(listOf(1f, 2f), inherited.dashArray)
        assertEquals(
            PaintOrderSlot.STROKE,
            text.runs[1]
                .style.paintOrder
                .first(),
        )
    }

    /** @covers SVG11.11.2.01 */
    @Test
    fun `a paint server that is not there leaves the colour behind it`() {
        val fallback = Paint.Ref("missing", Paint.Solid(TestColors.RED))
        val text = projectText(Style(fill = fallback, stroke = Paint.Ref("missing"))) { +"a" }

        val style = text.runs.single().style
        assertEquals<ResolvedPaint>(ResolvedPaint.Solid(TestColors.RED), style.fill)
        assertNull(style.stroke)
    }

    @Test
    fun `a paint server is read once for all parts that are painted alike`() {
        val messages = mutableListOf<String>()

        projectText(Style(fill = Paint.Ref("missing")), { messages += it.message }) {
            +"a"
            tspan(style = Style(fill = Paint.Solid(TestColors.RED))) { +"b" }
            tspan(style = Style(fontWeight = 700, letterSpacing = 2f)) { +"c" }
            +"d"
        }

        assertEquals(1, messages.size, messages.toString())
    }

    @Test
    fun `the outline belongs to the layer box and not to the geometry box`() {
        val plain = projectText(Style(fontSize = 10f)) { +"abc" }
        val outlined = projectText(Style(fontSize = 10f, stroke = Paint.Solid(TestColors.RED), strokeWidth = 6f)) { +"abc" }

        assertEquals(plain.geometryBox, outlined.geometryBox)
        // Half the width, as far as the miter limit of 4 lets a corner reach.
        assertEquals(plain.localBounds.x - 12f, outlined.localBounds.x)
        assertEquals(plain.localBounds.bottom + 12f, outlined.localBounds.bottom)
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
                        stop(0f, TestColors.RED)
                        stop(1f, TestColors.BLUE)
                    }
                }
                text(x = 5f, y = 50f, style = style, block = content)
            }
        }
    val root = VektorPipeline.renderTree(doc, onIssue = onIssue).single()
    return asTextLike(asContainer(root).children.single())
}
