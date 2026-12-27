package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.ResolvedTextDecoration
import com.parsleyj.vektor.core.projection.TextLinePaint
import com.parsleyj.vektor.core.projection.internal.domain.TextFlattening
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * How the lines of `text-decoration` reach a text and its parts. A line runs along everything inside
 * the element that declares it, with the paints of that element.
 *
 * `textDecoration` is not in [Style.INITIAL]: an unset value stays `null` through the cascade, so
 * nodes without it aren't built again, and [ResolvedStyle.textDecoration] gives [TextDecoration.NONE].
 */
class TextDecorationCascadeTest {
    private val cascade = InheritingCascadeStyle()

    @Test
    fun `a text without decoration around it has none`() {
        val style = cascadedText(around = Style(), own = Style())
        assertEquals(TextDecoration.NONE, ResolvedStyle(style).textDecoration)
        assertEquals(ResolvedTextDecoration.NONE, linesOf(Style.INITIAL, Style()))
    }

    @Test
    fun `a text has the line of the element around it`() {
        assertEquals(UNDERLINE, cascadedText(around = Style(textDecoration = UNDERLINE), own = Style()).textDecoration?.copy())
    }

    @Test
    fun `the lines of a text join those of the element around it`() {
        val style = cascadedText(around = Style(textDecoration = UNDERLINE), own = Style(textDecoration = LINE_THROUGH))
        assertEquals(UNDERLINE.copy(lineThrough = true), style.textDecoration?.copy())
    }

    @Test
    fun `a second cascade changes nothing`() {
        val doc =
            document(
                around = Style(textDecoration = UNDERLINE, fill = Paint.Solid(RED)),
                own = Style(textDecoration = LINE_THROUGH, fill = Paint.Solid(BLUE)),
            )
        val once = cascade(doc, NoopIssueSink)
        assertEquals(once, cascade(once, NoopIssueSink))
    }

    @Test
    fun `a part of a text has its own line`() {
        val lines = linesOf(Style.INITIAL, Style(textDecoration = LINE_THROUGH, fill = Paint.Solid(BLUE)))
        assertEquals(ResolvedTextDecoration(underline = null, overline = null, lineThrough = line(BLUE)), lines)
    }

    @Test
    fun `a part of a text has the line of the text`() {
        val lines = linesOf(Style(textDecoration = UNDERLINE, fill = Paint.Solid(RED)), Style(fill = Paint.Solid(BLUE)))
        assertEquals(ResolvedTextDecoration(underline = line(RED), overline = null, lineThrough = null), lines)
    }

    @Test
    fun `the line of a part joins that of the text`() {
        val lines =
            linesOf(
                Style(textDecoration = UNDERLINE, fill = Paint.Solid(RED)),
                Style(textDecoration = LINE_THROUGH, fill = Paint.Solid(BLUE)),
            )
        assertEquals(ResolvedTextDecoration(underline = line(RED), overline = null, lineThrough = line(BLUE)), lines)
    }

    private fun cascadedText(
        around: Style,
        own: Style,
    ): Style = assertIs<SvgText>(cascade(document(around, own), NoopIssueSink).root.children.single()).style

    private fun document(
        around: Style,
        own: Style,
    ): SvgDocument =
        Build.document {
            svg(viewBox = null, style = around) {
                text(x = 0f, y = 0f, style = own) { +"hi" }
            }
        }

    private fun linesOf(
        text: Style,
        part: Style,
    ): ResolvedTextDecoration {
        val runs = persistentListOf(SvgTextRun.Tspan(style = part, runs = persistentListOf(SvgTextRun.Text("a"))))
        return TextFlattening
            .flatten(runs, cascadedText(Style(), text), SvgDocument.placeholder(), NoopIssueSink)
            .single()
            .style
            .textDecoration
    }

    private fun line(color: Color.Resolved): TextLinePaint = TextLinePaint(ResolvedPaint.Solid(color), stroke = null)

    private companion object {
        private val UNDERLINE = TextDecoration(underline = true, overline = false, lineThrough = false)
        private val LINE_THROUGH = TextDecoration(underline = false, overline = false, lineThrough = true)
        private val RED = Color.Resolved(1f, 0f, 0f, 1f)
        private val BLUE = Color.Resolved(0f, 0f, 1f, 1f)
    }
}
