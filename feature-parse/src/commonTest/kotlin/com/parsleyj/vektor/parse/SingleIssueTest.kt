package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.SourceLoc
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A value that cannot be read gives one issue, at its element, and a value that is applied gives none. */
class SingleIssueTest {
    @Test
    fun `an unreadable value gives one issue at its element`() =
        runTest {
            val properties =
                "fill stroke-width clip-path mask marker marker-start filter opacity font-weight color"
                    .split(
                        ' ',
                    )
            for (policy in listOf(CssPolicy.None, CssPolicy.Inline)) {
                for (property in properties) {
                    for (attribute in listOf(
                        "$property=\"oops\"",
                        "style=\"$property:oops\"",
                        "style=\"$property:nope(1)\"",
                    )) {
                        for (element in listOf("rect", "g", "text")) {
                            val issues = issues(svg = "<svg>\n  <$element $attribute/></svg>", css = policy)
                            assertEquals(
                                expected =
                                    listOf(
                                        element = SourceLoc(line = 2, column = 3),
                                    ),
                                actual =
                                    issues.map {
                                        it.source
                                    },
                                message = "$element $attribute: $issues",
                            )
                        }
                        val run = issues(svg = "<svg><text>\n<tspan $attribute>a</tspan></text></svg>", css = policy)
                        assertEquals(
                            expected = listOf(element = SourceLoc(line = 2, column = 1)),
                            actual =
                                run.map {
                                    it.source
                                },
                            message = "tspan $attribute: $run",
                        )
                    }
                }
                val unknown = issues(svg = "<svg>\n<rect style=\"colour:red\"/></svg>", css = policy)
                assertEquals(
                    expected = listOf(element = SourceLoc(line = 2, column = 1)),
                    actual = unknown.map { it.source },
                )
            }
        }

    @Test
    fun `an unreadable filter names the function in the same issue`() =
        runTest {
            assertEquals(
                expected =
                    listOf(
                        element = "could not parse filter: blur(oops); ignoring the declaration (blur(): cannot parse length 'oops')",
                    ),
                actual = issues(svg = """<svg><rect style="filter:blur(oops)"/></svg>""").map { it.message },
            )
        }

    @Test
    fun `an inline transform that applies gives no issue`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect style="transform:translate(1 2)"/></svg>""")
            assertEquals(
                expected = Affine.translate(tx = 1f, ty = 2f),
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).transform,
            )
            assertEquals(expected = emptyList(), actual = result.issues)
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
                assertEquals(expected = emptyList(), actual = issues(svg = "<svg><$element/></svg>"), message = element)
            }
            for (element in listOf("path", "g", "svg", "circle")) {
                val messages = issues(svg = "<svg><$element style=\"width:3\"/></svg>").map { it.message }
                assertEquals(
                    expected = listOf(element = "unknown style property 'width'; skipped"),
                    actual = messages,
                    message = element,
                )
            }
        }

    @Test
    fun `a transform that is not applied gives a true message`() =
        runTest {
            val units = """<rect style="transform:translate(10em)"/>"""
            val expected = "could not parse transform: translate(10em); ignoring the declaration"
            assertEquals(
                expected = listOf(element = expected),
                actual = issues(svg = "<svg>$units</svg>").map { it.message },
            )
            assertEquals(
                expected =
                    listOf(
                        element = expected,
                    ),
                actual =
                    issues(svg = "<svg><style>rect{transform:translate(10em)}</style><rect/></svg>").map {
                        it.message
                    },
            )
            assertEquals(
                expected = listOf(element = "unknown style property 'transform'; skipped"),
                actual =
                    issues(
                        svg = """<svg><rect style="transform:scale(2)"/></svg>""",
                        css = CssPolicy.None,
                    ).map { it.message },
            )
        }

    private suspend fun issues(
        svg: String,
        css: CssPolicy = CssPolicy.Inline,
    ): List<SvgIssue> = VektorParser.parse(xml = svg, css = css).issues
}
