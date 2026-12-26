package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.SourceLoc
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SvgRect
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A value that cannot be read gives one issue, at its element, and a value that is applied gives none. */
class SingleIssueTest {
    @Test
    fun `an unreadable value gives one issue at its element`() =
        runTest {
            val properties = "fill stroke-width clip-path mask marker marker-start filter opacity font-weight color".split(' ')
            for (policy in listOf(CssPolicy.None, CssPolicy.Inline)) {
                for (property in properties) {
                    for (attribute in listOf("$property=\"oops\"", "style=\"$property:oops\"", "style=\"$property:nope(1)\"")) {
                        for (element in listOf("rect", "g", "text")) {
                            val issues = issues("<svg>\n  <$element $attribute/></svg>", policy)
                            assertEquals(listOf(SourceLoc(2, 3)), issues.map { it.source }, "$element $attribute: $issues")
                        }
                        val run = issues("<svg><text>\n<tspan $attribute>a</tspan></text></svg>", policy)
                        assertEquals(listOf(SourceLoc(2, 1)), run.map { it.source }, "tspan $attribute: $run")
                    }
                }
                val unknown = issues("<svg>\n<rect style=\"colour:red\"/></svg>", policy)
                assertEquals(listOf(SourceLoc(2, 1)), unknown.map { it.source })
            }
        }

    @Test
    fun `an unreadable filter names the function in the same issue`() =
        runTest {
            assertEquals(
                listOf("could not parse filter: blur(oops); ignoring the declaration (blur(): cannot parse length 'oops')"),
                issues("""<svg><rect style="filter:blur(oops)"/></svg>""").map { it.message },
            )
        }

    @Test
    fun `an inline transform that applies gives no issue`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect style="transform:translate(1 2)"/></svg>""")
            assertEquals(
                Affine.translate(1f, 2f),
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).transform,
            )
            assertEquals(emptyList(), result.issues)
        }

    @Test
    fun `inline geometry gives an issue only where it does not apply`() =
        runTest {
            for (element in listOf(
                "rect style=\"x:1;rx:2;width:3px\"",
                "circle style=\"cx:1;r:2\"",
                "ellipse style=\"rx:1;ry:auto\"",
                "line style=\"x1:1;y2:2\"",
            )) {
                assertEquals(emptyList(), issues("<svg><$element/></svg>"), element)
            }
            for (element in listOf("path", "g", "svg", "circle")) {
                val messages = issues("<svg><$element style=\"width:3\"/></svg>").map { it.message }
                assertEquals(listOf("unknown style property 'width'; skipped"), messages, element)
            }
        }

    @Test
    fun `a transform that is not applied gives a true message`() =
        runTest {
            val units = """<rect style="transform:translate(10em)"/>"""
            val expected = "could not parse transform: translate(10em); ignoring the declaration"
            assertEquals(listOf(expected), issues("<svg>$units</svg>").map { it.message })
            assertEquals(listOf(expected), issues("<svg><style>rect{transform:translate(10em)}</style><rect/></svg>").map { it.message })
            assertEquals(
                listOf("unknown style property 'transform'; skipped"),
                issues("""<svg><rect style="transform:scale(2)"/></svg>""", CssPolicy.None).map { it.message },
            )
        }

    private suspend fun issues(
        svg: String,
        css: CssPolicy = CssPolicy.Inline,
    ): List<SvgIssue> = VektorParser.parse(svg, css = css).issues
}
