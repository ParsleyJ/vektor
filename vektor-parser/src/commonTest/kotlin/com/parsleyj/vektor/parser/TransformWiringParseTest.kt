package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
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
                    """<svg>
                        <linearGradient id="g" gradientTransform="translate(10-20)"/>
                        <pattern id="p" patternTransform="matrix(1 0 0 1 .5.5)"/>
                    </svg>""",
                )
            val children = result.doc.root.children
            assertEquals(Affine.translate(10f, -20f), assertIs<SvgLinearGradient>(children[0]).gradientTransform)
            assertEquals(Affine.translate(0.5f, 0.5f), assertIs<SvgPattern>(children[1]).patternTransform)
            assertTrue(result.issues.isEmpty(), result.issues.toString())
        }

    @Test
    fun `missing arguments and junk invalidate the entire transform with one warning`() =
        runTest {
            for (args in listOf("10,", ",10", "10,,20", "10, ,20", "10-20x", "10e+")) {
                assertRefusedWithOneWarning("scale(2) translate($args)")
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
                assertRefusedWithOneWarning(raw)
            }
        }

    @Test
    fun `transform parses on the root svg`() =
        runTest {
            val result = VektorParser.parse("""<svg transform="translate(10, 20)"/>""")
            assertEquals(Affine.translate(10f, 20f), result.doc.root.transform)
        }

    @Test
    fun `transform parses on every shape`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                <circle r="1" transform="translate(1)"/>
                <rect width="1" height="1" transform="translate(2)"/>
                <ellipse rx="1" ry="1" transform="translate(3)"/>
                <line x2="1" y2="1" transform="translate(4)"/>
                <polygon points="0,0 1,0 1,1" transform="translate(5)"/>
                <polyline points="0,0 1,1" transform="translate(6)"/>
            </svg>""",
                )
            val children = result.doc.root.children
            assertEquals(Affine.translate(1f, 0f), assertIs<SvgCircle>(children[0]).transform)
            assertEquals(Affine.translate(2f, 0f), assertIs<SvgRect>(children[1]).transform)
            assertEquals(Affine.translate(3f, 0f), assertIs<SvgEllipse>(children[2]).transform)
            assertEquals(Affine.translate(4f, 0f), assertIs<SvgLine>(children[3]).transform)
            assertEquals(Affine.translate(5f, 0f), assertIs<SvgPolygon>(children[4]).transform)
            assertEquals(Affine.translate(6f, 0f), assertIs<SvgPolyline>(children[5]).transform)
        }

    @Test
    fun `missing transform defaults to identity`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle r="1"/></svg>""")
            assertEquals(Affine.identity(), assertIs<SvgCircle>(result.doc.root.children[0]).transform)
        }

    @Test
    fun `malformed transform warns and ignores the whole attribute`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle r="1" transform="translate(10) rote(45)"/></svg>""")
            val circle = assertIs<SvgCircle>(result.doc.root.children[0])
            assertEquals(
                Affine.identity(),
                circle.transform,
                "no valid-prefix recovery: the whole attribute must be ignored",
            )
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "transform" in it.message },
                "expected a transform warning; issues: ${result.issues}",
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
                val result = VektorParser.parse("<svg>$shape</svg>")
                val children = result.doc.root.children
                val circle = assertIs<SvgCircle>(children.last())
                assertEquals(parseSvgTransform("translate(40,10) rotate(90)"), circle.transform, shape)
                assertNoRefusedTransform(result)
            }
        }

    @Test
    fun `a css transform with a unit it cannot read is ignored with one warning`() =
        runTest {
            val inline = """<circle r="1" style="transform: translate(10em)"/>"""
            val rule = """<style>circle{transform: translate(10em)}</style><circle r="1"/>"""
            for (shape in listOf(inline, rule)) {
                val result = VektorParser.parse("<svg>$shape</svg>")
                assertEquals(
                    Affine.identity(),
                    assertIs<SvgCircle>(
                        result.doc.root.children
                            .last(),
                    ).transform,
                    shape,
                )
                assertEquals(
                    listOf("could not parse transform: translate(10em); ignoring the declaration"),
                    result.issues.map { it.message },
                    shape,
                )
            }
        }

    @Test
    fun `units work in gradient and pattern transforms`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                        <linearGradient id="g" gradientTransform="rotate(90deg)"/>
                        <pattern id="p" patternTransform="translate(10px 20px) skewX(0.125turn)"/>
                    </svg>""",
                )
            val children = result.doc.root.children
            assertEquals(parseSvgTransform("rotate(90)"), assertIs<SvgLinearGradient>(children[0]).gradientTransform)
            assertEquals(
                parseSvgTransform("translate(10 20) skewX(45)"),
                assertIs<SvgPattern>(children[1]).patternTransform,
            )
            assertNoRefusedTransform(result)
        }

    private fun assertNoRefusedTransform(result: ParseResult) {
        assertTrue(result.issues.none { "could not parse" in it.message }, result.issues.toString())
    }

    private suspend fun assertRefusedWithOneWarning(raw: String) {
        val result = VektorParser.parse("""<svg><circle r="1" transform="$raw"/></svg>""")
        assertEquals(Affine.identity(), assertIs<SvgCircle>(result.doc.root.children[0]).transform, raw)
        val issue = result.issues.single()
        assertEquals(Severity.Warning, issue.severity)
        assertEquals("""could not parse transform="$raw"; ignoring the attribute""", issue.message)
    }
}
