package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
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

    private suspend fun style(body: String): Style =
        assertIs<SvgRect>(
            VektorParser
                .parse("<svg>$body</svg>")
                .doc.root.children
                .single(),
        ).style
}
