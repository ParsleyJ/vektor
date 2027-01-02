package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.ResolvedTextDecoration
import com.parsleyj.vektor.scene.projection.TextLinePaint
import com.parsleyj.vektor.core.projection.internal.domain.TextFlattening
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextDecoration
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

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
        assertEquals(expected = TextDecoration.NONE, actual = ResolvedStyle(style = style).textDecoration)
        assertEquals(expected = ResolvedTextDecoration.NONE, actual = linesOf(text = Style.INITIAL, part = Style()))
    }

    @Test
    fun `a text has the line of the element around it`() {
        assertEquals(
            expected = UNDERLINE,
            actual = cascadedText(around = Style(textDecoration = UNDERLINE), own = Style()).textDecoration?.copy(),
        )
    }

    @Test
    fun `the lines of a text join those of the element around it`() {
        val style = cascadedText(around = Style(textDecoration = UNDERLINE), own = Style(textDecoration = LINE_THROUGH))
        assertEquals(expected = UNDERLINE.copy(lineThrough = true), actual = style.textDecoration?.copy())
    }

    @Test
    fun `a second cascade changes nothing`() {
        val doc =
            document(
                around = Style(textDecoration = UNDERLINE, fill = Paint.Solid(color = RED)),
                own = Style(textDecoration = LINE_THROUGH, fill = Paint.Solid(color = BLUE)),
            )
        val once = cascade(doc = doc, onIssue = NoopIssueSink)
        assertEquals(expected = once, actual = cascade(doc = once, onIssue = NoopIssueSink))
    }

    @Test
    fun `a part of a text has its own line`() {
        val lines =
            linesOf(text = Style.INITIAL, part = Style(textDecoration = LINE_THROUGH, fill = Paint.Solid(color = BLUE)))
        assertEquals(
            expected = ResolvedTextDecoration(underline = null, overline = null, lineThrough = line(color = BLUE)),
            actual = lines,
        )
    }

    @Test
    fun `a part of a text has the line of the text`() {
        val lines =
            linesOf(
                text = Style(textDecoration = UNDERLINE, fill = Paint.Solid(color = RED)),
                part = Style(fill = Paint.Solid(color = BLUE)),
            )
        assertEquals(
            expected = ResolvedTextDecoration(underline = line(color = RED), overline = null, lineThrough = null),
            actual = lines,
        )
    }

    @Test
    fun `the line of a part joins that of the text`() {
        val lines =
            linesOf(
                text = Style(textDecoration = UNDERLINE, fill = Paint.Solid(color = RED)),
                part = Style(textDecoration = LINE_THROUGH, fill = Paint.Solid(color = BLUE)),
            )
        assertEquals(
            expected =
                ResolvedTextDecoration(
                    underline = line(color = RED),
                    overline = null,
                    lineThrough = line(color = BLUE),
                ),
            actual = lines,
        )
    }

    private fun cascadedText(
        around: Style,
        own: Style,
    ): Style =
        assertIs<SvgText>(
            value = cascade(doc = document(around = around, own = own), onIssue = NoopIssueSink).root.children.single(),
        ).style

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
        val runs =
            persistentListOf(SvgTextRun.Tspan(style = part, runs = persistentListOf(SvgTextRun.Text(content = "a"))))
        return TextFlattening
            .flatten(
                runs = runs,
                rootStyle = cascadedText(around = Style(), own = text),
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            ).single()
            .style
            .textDecoration
    }

    private fun line(color: Color.Resolved): TextLinePaint =
        TextLinePaint(fill = ResolvedPaint.Solid(color = color), stroke = null)

    private companion object {
        private val UNDERLINE = TextDecoration(underline = true, overline = false, lineThrough = false)
        private val LINE_THROUGH = TextDecoration(underline = false, overline = false, lineThrough = true)
        private val RED = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
        private val BLUE = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)
    }
}
