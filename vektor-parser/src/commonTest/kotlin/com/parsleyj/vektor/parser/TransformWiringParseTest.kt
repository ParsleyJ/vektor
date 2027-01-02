package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransform
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Wiring coverage: the `transform=` attribute is extracted on the root
 * `<svg>` and every shape, fed through `parseSvgTransform`, and follows
 * the whole-attribute error policy (warn + identity). The CSS `transform`
 * property, inline or in a rule, and the transforms of gradients and
 * patterns are read with the same grammar.
 */
class TransformWiringParseTest {
    @Test
    fun `packed arguments work in gradient and pattern transforms`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                        <linearGradient id="g" gradientTransform="translate(10-20)"/>
                        <pattern id="p" patternTransform="matrix(1 0 0 1 .5.5)"/>
                    </svg>""",
                )
            val children = result.doc.root.children
            assertEquals(
                expected = Affine.translate(tx = 10f, ty = -20f),
                actual = assertIs<SvgLinearGradient>(value = children[0]).gradientTransform,
            )
            assertEquals(
                expected = Affine.translate(tx = 0.5f, ty = 0.5f),
                actual = assertIs<SvgPattern>(value = children[1]).patternTransform,
            )
            assertTrue(actual = result.issues.isEmpty(), message = result.issues.toString())
        }

    @Test
    fun `missing arguments and junk invalidate the entire transform with one warning`() =
        runTest {
            for (args in listOf("10,", ",10", "10,,20", "10, ,20", "10-20x", "10e+")) {
                assertRefusedWithOneWarning(raw = "scale(2) translate($args)")
            }
        }

    @Test
    fun `a unit in the wrong place or an unknown one invalidates the entire transform with one warning`() =
        runTest {
            val refused =
                listOf(
                    "translate(10deg)",
                    "translate(0deg)",
                    "translate(10px 1turn)",
                    "rotate(10px)",
                    "rotate(0px)",
                    "rotate(45 10deg 10)",
                    "rotate(45deg 10px 10rad)",
                    "skewX(10px)",
                    "skewY(10px)",
                    "scale(2px)",
                    "scale(2 2deg)",
                    "matrix(1 0 0 1 10px 20)",
                    "translate(1em)",
                    "translate(1e)",
                    "translate(10%)",
                    "translate(10mm)",
                    "translate(10pxx)",
                    "rotate(45degrees)",
                    "rotate(45 deg)",
                    "translate(10 px)",
                    "translate(px)",
                    "translate(10,px)",
                    "rotate(deg)",
                    "translate(10px-20px)",
                    "translate(10px.5)",
                    "translate(10px20)",
                    "rotate(45deg+10 10)",
                    "translate(10px,)",
                    "translate(10px",
                    "translate(10px) rotate(10px)",
                )
            for (raw in refused) {
                assertRefusedWithOneWarning(raw = raw)
            }
        }

    @Test
    fun `transform parses on the root svg`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg transform="translate(10, 20)"/>""")
            assertEquals(expected = Affine.translate(tx = 10f, ty = 20f), actual = result.doc.root.transform)
        }

    @Test
    fun `transform parses on every shape`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                <circle r="1" transform="translate(1)"/>
                <rect width="1" height="1" transform="translate(2)"/>
                <ellipse rx="1" ry="1" transform="translate(3)"/>
                <line x2="1" y2="1" transform="translate(4)"/>
                <polygon points="0,0 1,0 1,1" transform="translate(5)"/>
                <polyline points="0,0 1,1" transform="translate(6)"/>
            </svg>""",
                )
            val children = result.doc.root.children
            assertEquals(
                expected = Affine.translate(tx = 1f, ty = 0f),
                actual = assertIs<SvgCircle>(value = children[0]).transform,
            )
            assertEquals(
                expected = Affine.translate(tx = 2f, ty = 0f),
                actual = assertIs<SvgRect>(value = children[1]).transform,
            )
            assertEquals(
                expected = Affine.translate(tx = 3f, ty = 0f),
                actual = assertIs<SvgEllipse>(value = children[2]).transform,
            )
            assertEquals(
                expected = Affine.translate(tx = 4f, ty = 0f),
                actual = assertIs<SvgLine>(value = children[3]).transform,
            )
            assertEquals(
                expected = Affine.translate(tx = 5f, ty = 0f),
                actual = assertIs<SvgPolygon>(value = children[4]).transform,
            )
            assertEquals(
                expected = Affine.translate(tx = 6f, ty = 0f),
                actual = assertIs<SvgPolyline>(value = children[5]).transform,
            )
        }

    @Test
    fun `missing transform defaults to identity`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle r="1"/></svg>""")
            assertEquals(
                expected = Affine.identity(),
                actual = assertIs<SvgCircle>(value = result.doc.root.children[0]).transform,
            )
        }

    @Test
    fun `malformed transform warns and ignores the whole attribute`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle r="1" transform="translate(10) rote(45)"/></svg>""")
            val circle = assertIs<SvgCircle>(value = result.doc.root.children[0])
            assertEquals(
                expected = Affine.identity(),
                actual = circle.transform,
                message = "no valid-prefix recovery: the whole attribute must be ignored",
            )
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning && "transform" in it.message },
                message = "expected a transform warning; issues: ${result.issues}",
            )
        }

    @Test
    fun `units work in the attribute the inline property and a style rule`() =
        runTest {
            val raw = "translate(40px,10px) rotate(0.25turn)"
            val shapes =
                listOf(
                    """<circle r="1" transform="$raw"/>""",
                    """<circle r="1" style="transform:$raw"/>""",
                    """<style>circle{transform:$raw}</style><circle r="1"/>""",
                    """<style>circle{transform:$raw}</style><circle r="1" transform="scale(2)"/>""",
                )
            for (shape in shapes) {
                val result = VektorParser.parse(xml = "<svg>$shape</svg>")
                val children = result.doc.root.children
                val circle = assertIs<SvgCircle>(value = children.last())
                assertEquals(
                    expected = parseSvgTransform(raw = "translate(40,10) rotate(90)"),
                    actual = circle.transform,
                    message = shape,
                )
                assertNoRefusedTransform(result = result)
            }
        }

    @Test
    fun `a css transform with a unit it cannot read is ignored with one warning`() =
        runTest {
            val inline = """<circle r="1" style="transform: translate(10em)"/>"""
            val rule = """<style>circle{transform: translate(10em)}</style><circle r="1"/>"""
            for (shape in listOf(inline, rule)) {
                val result = VektorParser.parse(xml = "<svg>$shape</svg>")
                assertEquals(
                    expected = Affine.identity(),
                    actual =
                        assertIs<SvgCircle>(
                            value =
                                result.doc.root.children
                                    .last(),
                        ).transform,
                    message = shape,
                )
                assertEquals(
                    expected = listOf(element = "could not parse transform: translate(10em); ignoring the declaration"),
                    actual = result.issues.map { it.message },
                    message = shape,
                )
            }
        }

    @Test
    fun `units work in gradient and pattern transforms`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                        <linearGradient id="g" gradientTransform="rotate(90deg)"/>
                        <pattern id="p" patternTransform="translate(10px 20px) skewX(0.125turn)"/>
                    </svg>""",
                )
            val children = result.doc.root.children
            assertEquals(
                expected = parseSvgTransform(raw = "rotate(90)"),
                actual = assertIs<SvgLinearGradient>(value = children[0]).gradientTransform,
            )
            assertEquals(
                expected = parseSvgTransform(raw = "translate(10 20) skewX(45)"),
                actual = assertIs<SvgPattern>(value = children[1]).patternTransform,
            )
            assertNoRefusedTransform(result = result)
        }

    private fun assertNoRefusedTransform(result: ParseResult) {
        assertTrue(actual = result.issues.none { "could not parse" in it.message }, message = result.issues.toString())
    }

    private suspend fun assertRefusedWithOneWarning(raw: String) {
        val result = VektorParser.parse(xml = """<svg><circle r="1" transform="$raw"/></svg>""")
        assertEquals(
            expected = Affine.identity(),
            actual = assertIs<SvgCircle>(value = result.doc.root.children[0]).transform,
            message = raw,
        )
        val issue = result.issues.single()
        assertEquals(expected = Severity.Warning, actual = issue.severity)
        assertEquals(expected = """could not parse transform="$raw"; ignoring the attribute""", actual = issue.message)
    }
}
