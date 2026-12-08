package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextAnchor
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * `<text>` + `<tspan>` parse into [SvgText] runs; the font
 * properties land on both attribute surfaces; whitespace collapses
 * per the SVG default.
 */
class TextParseTest {
    @Test
    public fun `empty family lists inherit and nonempty declarations survive`() =
        runTest {
            for (case in listOf(
                ", ," to null,
                "'', '   ', &quot;&quot;" to null,
                "', '" to "', '",
                "'', serif" to "'', serif",
            )) {
                val raw = case.first
                val declared = case.second
                val doc = VektorParser.parse("""<svg font-family="monospace"><text font-family="$raw">Hi</text></svg>""").doc
                assertEquals(declared, assertIs<SvgText>(doc.root.children.single()).style.fontFamily, raw)
            }
        }

    /** @covers SVG11.10.10.01, SVG11.10.10.02 */
    @Test
    fun `text parses position font properties and content`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><text x="10" y="20" font-family="Arial, sans-serif" font-size="24"
               font-weight="bold" font-style="italic" text-anchor="middle">Hi</text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(10f, t.x)
            assertEquals(20f, t.y)
            assertEquals("Arial, sans-serif", t.style.fontFamily, "declared list kept")
            assertEquals(24f, t.style.fontSize)
            assertEquals(700, t.style.fontWeight)
            assertEquals(FontStyle.ITALIC, t.style.fontStyle)
            assertEquals(TextAnchor.MIDDLE, t.style.textAnchor)
            assertEquals("Hi", assertIs<SvgTextRun.Text>(t.runs.single()).content)
        }

    @Test
    fun `tspans nest with pen controls and style layers`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><text x="0" y="0">a<tspan dx="2" dy="3" fill="green">b<tspan x="50">c</tspan></tspan>d</text></svg>""",
                )
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(3, t.runs.size)
            assertEquals("a", assertIs<SvgTextRun.Text>(t.runs[0]).content)
            val span = assertIs<SvgTextRun.Tspan>(t.runs[1])
            assertEquals(2f, span.dx)
            assertEquals(3f, span.dy)
            assertNull(span.x)
            assertEquals("b", assertIs<SvgTextRun.Text>(span.runs[0]).content)
            val inner = assertIs<SvgTextRun.Tspan>(span.runs[1])
            assertEquals(50f, inner.x.let { checkNotNull(it) })
            assertEquals("d", assertIs<SvgTextRun.Text>(t.runs[2]).content)
        }

    @Test
    fun `coordinate lists keep the first value`() =
        runTest {
            val result = VektorParser.parse("""<svg><text x="10 20 30" y="5,6">abc</text></svg>""")
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(10f, t.x)
            assertEquals(5f, t.y)
        }

    @Test
    fun `whitespace collapses per the SVG default`() =
        runTest {
            val result =
                VektorParser.parse(
                    "<svg><text x=\"0\" y=\"0\">\n   Hello\n   <tspan>world</tspan>\n</text></svg>",
                )
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(2, t.runs.size, "the trailing whitespace-only run is dropped")
            // Leading whitespace of the element trims; the internal run of
            // spaces (newline + indentation) folds to one separator space.
            assertEquals("Hello ", assertIs<SvgTextRun.Text>(t.runs[0]).content)
            assertEquals(
                "world",
                assertIs<SvgTextRun.Text>(assertIs<SvgTextRun.Tspan>(t.runs[1]).runs.single()).content,
            )
        }

    @Test
    fun `font-size keywords and units resolve to user units`() =
        runTest {
            val result = VektorParser.parse("""<svg><text x="0" y="0" font-size="12pt">a</text></svg>""")
            val t =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(16f, t.style.fontSize.let { checkNotNull(it) }, absoluteTolerance = 1e-3f)
        }
}
