package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

/** The reference in `url(...)` may stand in quotes and between blanks. */
class QuotedReferenceTest {
    @Test
    fun `every property that takes a reference takes it in quotes and with blanks`() =
        runTest {
            for (property in listOf("fill", "stroke", "clip-path", "mask", "marker", "marker-start", "filter")) {
                val expected = style("""<rect $property="url(#a)"/>""")
                assertNotEquals(Style(), expected, property)
                for (form in listOf("url('#a')", "url( #a )", "url( '#a' )", "url(\n'#a'\n)", "url(&quot;#a&quot;)", " url('#a') ")) {
                    assertEquals(expected, style("""<rect $property="$form"/>"""), "$property=$form")
                    assertEquals(expected, style("""<rect style="$property:$form"/>"""), "$property:$form")
                    assertEquals(expected, style("<style>rect{$property:$form}</style><rect/>"), "rule $property:$form")
                }
            }
        }

    @Test
    fun `a fallback after a quoted reference is read`() =
        runTest {
            for (fallback in listOf("red", "none", "currentColor")) {
                val expected = style("""<rect fill="url(#a) $fallback"/>""")
                assertEquals(expected, style("""<rect fill="url('#a') $fallback"/>"""))
                assertEquals(expected, style("""<rect style="fill:url( '#a' )$fallback"/>"""))
            }
        }

    @Test
    fun `a reference to another file or a broken one is not read`() =
        runTest {
            for (property in listOf("fill", "clip-path", "mask", "marker", "filter")) {
                for (form in listOf("url(file.svg#a)", "url('file.svg#a')", "url('#a)", "url(#a", "url('#a' b)", "url()", "url('')")) {
                    val result = VektorParser.parse("""<svg><rect $property="$form"/></svg>""")
                    assertEquals(
                        Style(),
                        assertIs<SvgRect>(
                            result.doc.root.children
                                .single(),
                        ).style,
                        "$property=$form",
                    )
                    assertEquals(listOf("""could not parse $property="$form"; treating as unset"""), result.issues.map { it.message })
                }
            }
        }

    @Test
    fun `a hex escape in a url names the decoded identifier`() =
        runTest {
            for (
            body in
            listOf(
                """<rect fill="url(#M\69 XeD)"/>""",
                """<rect style="fill:url(#M\69 XeD)"/>""",
                """<style>rect{fill:url(#M\69 XeD)}</style><rect/>""",
            )
            ) {
                assertEquals("MiXeD", assertIs<Paint.Ref>(style(body).fill).id, body)
            }
        }

    @Test
    fun `an escaped closing parenthesis does not end an unquoted url`() =
        runTest {
            for (
            body in
            listOf(
                """<rect fill="url(#Mi\)XeD)"/>""",
                """<rect style="fill:url(#Mi\)XeD)"/>""",
                """<style>rect{fill:url(#Mi\)XeD)}</style><rect/>""",
            )
            ) {
                assertEquals("Mi)XeD", assertIs<Paint.Ref>(style(body).fill).id, body)
            }
        }

    @Test
    fun `an escape in a clip-path or mask url names the decoded identifier`() =
        runTest {
            for (
            body in
            listOf(
                """<rect clip-path="url(#cl\69 p)"/>""",
                """<rect style="clip-path:url(#cl\69 p)"/>""",
                """<style>rect{clip-path:url(#cl\69 p)}</style><rect/>""",
            )
            ) {
                assertEquals(ClipPathValue.Ref("clip"), style(body).clipPath, body)
            }
            for (
            body in
            listOf(
                """<rect mask="url(#m\61 sk)"/>""",
                """<rect style="mask:url(#m\61 sk)"/>""",
                """<style>rect{mask:url(#m\61 sk)}</style><rect/>""",
            )
            ) {
                assertEquals(MaskValue.Ref("mask"), style(body).mask, body)
            }
        }

    @Test
    fun `an escaped quote inside a quoted url names the quote`() =
        runTest {
            for (
            body in
            listOf(
                """<rect fill='url("#a\"b")'/>""",
                """<rect style='fill:url("#a\"b")'/>""",
                """<style>rect{fill:url("#a\"b")}</style><rect/>""",
            )
            ) {
                assertEquals("a\"b", assertIs<Paint.Ref>(style(body).fill).id, body)
            }
        }

    @Test
    fun `a comment outside the url is still removed`() =
        runTest {
            for (
            body in
            listOf(
                """<rect style="fill:/*x*/url(#a)"/>""",
                """<style>rect{fill:/*x*/url(#a)}</style><rect/>""",
            )
            ) {
                assertEquals("a", assertIs<Paint.Ref>(style(body).fill).id, body)
            }
        }

    @Test
    fun `a comment marker inside an unquoted url is part of the identifier`() =
        runTest {
            for (
            body in
            listOf(
                """<rect fill="url(#Mi/**/XeD)"/>""",
                """<rect style="fill:url(#Mi/**/XeD)"/>""",
                """<style>rect{fill:url(#Mi/**/XeD)}</style><rect/>""",
            )
            ) {
                assertEquals("Mi/**/XeD", assertIs<Paint.Ref>(style(body).fill).id, body)
            }
        }

    @Test
    fun `a comment marker inside a quoted url is kept`() =
        runTest {
            for (
            body in
            listOf(
                """<rect fill='url("#a/*x*/b")'/>""",
                """<rect style='fill:url("#a/*x*/b")'/>""",
                """<style>rect{fill:url("#a/*x*/b")}</style><rect/>""",
            )
            ) {
                assertEquals("a/*x*/b", assertIs<Paint.Ref>(style(body).fill).id, body)
            }
        }

    private suspend fun style(body: String): Style =
        assertIs<SvgRect>(
            VektorParser
                .parse("<svg>$body</svg>")
                .doc.root.children
                .single(),
        ).style
}
