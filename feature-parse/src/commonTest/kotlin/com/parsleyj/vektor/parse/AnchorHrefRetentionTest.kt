package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * RED: `<a>` must retain its hyperlink target through
 * parse → model instead of discarding it (the earlier behaviour
 * [AnchorParseTest] still pins: no issue is recorded either way).
 *
 * [SvgG.href] and [SvgTextRun.Tspan.href] are the model-side carriers
 * (see their KDoc); this class specifies that the parser populates them.
 * It currently fails because `parseAnchor`/`parseInlineAnchor`
 * (`ContainerHandlers.kt` / `TextHandlers.kt`) still call
 * `ctx.readHrefAttr()` only to discard the result — the GREEN phase must
 * thread the read value into `Build.g(..., href = ...)` and
 * `SvgTextRun.Tspan(..., href = ...)`.
 *
 * @covers SVG11.17.2.02
 */
class AnchorHrefRetentionTest {
    // ========================================================
    // Container <a> — href retention
    // ========================================================

    @Test
    fun `container a retains its href attribute on the SvgG`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><a href="https://example.com/target"><rect width="1" height="1"/></a></svg>""",
                )
            val a =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = "https://example.com/target",
                actual = a.href,
                message = "the <a>'s href attribute must be retained on the produced SvgG",
            )
        }

    @Test
    fun `container a retains its xlink href attribute on the SvgG`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg xmlns:xlink="http://www.w3.org/1999/xlink">""" +
                            """<a xlink:href="https://example.com/legacy"><circle r="5"/></a></svg>""",
                )
            val a =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = "https://example.com/legacy",
                actual = a.href,
                message = "the <a>'s xlink:href attribute must be retained on the produced SvgG",
            )
        }

    @Test
    fun `container a without href leaves the SvgG href null and well-formed`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><a><rect width="1" height="1"/></a></svg>""")
            val a =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(
                actual = a.href,
                message = "an <a> with no href attribute must project to a null href, not a placeholder",
            )
            assertEquals(expected = 1, actual = a.children.size, message = "the anchor's child must still be retained")
        }

    // ========================================================
    // Inline <a> inside <text> — href retention
    // ========================================================

    @Test
    fun `inline a retains its href attribute on the Tspan`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0"><a href="https://example.com/inline">Text</a></text></svg>""",
                )
            val text =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val tspan = assertIs<SvgTextRun.Tspan>(value = text.runs.single())
            assertEquals(
                expected = "https://example.com/inline",
                actual = tspan.href,
                message = "an inline <a>'s href must be retained on the produced Tspan",
            )
        }

    @Test
    fun `inline a without href leaves the Tspan href null and well-formed`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><text x="0" y="0"><a>Text</a></text></svg>""")
            val text =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val tspan = assertIs<SvgTextRun.Tspan>(value = text.runs.single())
            assertNull(
                actual = tspan.href,
                message = "an inline <a> with no href attribute must project to a null href",
            )
            assertEquals(
                expected = "Text",
                actual = assertIs<SvgTextRun.Text>(value = tspan.runs.single()).content,
                message = "the inline anchor's text content must still be retained",
            )
        }
}
