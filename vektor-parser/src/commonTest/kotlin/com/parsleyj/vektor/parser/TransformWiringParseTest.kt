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
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Wiring coverage: the `transform=` attribute is extracted on the root
 * `<svg>` and every shape, fed through `parseSvgTransform`, and follows
 * the whole-attribute error policy (warn + identity). CSS `transform`
 * inside `style=""` is a different grammar and stays out of scope: it
 * falls into the unknown-style-property warn-and-ignore path.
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
            for (args in listOf("10,", ",10", "10,,20", "10, ,20", "10px", "10-20x", "10e+")) {
                val raw = "scale(2) translate($args)"
                val result = VektorParser.parse("""<svg><circle r="1" transform="$raw"/></svg>""")
                assertEquals(Affine.identity(), assertIs<SvgCircle>(result.doc.root.children[0]).transform, raw)
                val issue = result.issues.single()
                assertEquals(Severity.Warning, issue.severity)
                assertEquals("""could not parse transform="$raw"; ignoring the attribute""", issue.message)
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
    fun `css transform in style attribute is an unknown property`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle r="1" style="transform: translate(10px)"/></svg>""")
            val circle = assertIs<SvgCircle>(result.doc.root.children[0])
            assertEquals(Affine.identity(), circle.transform)
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "unknown style property" in it.message },
                "expected the unknown-property warning; issues: ${result.issues}",
            )
        }
}
