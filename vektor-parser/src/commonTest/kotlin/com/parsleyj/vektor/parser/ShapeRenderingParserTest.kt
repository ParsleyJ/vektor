package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.ShapeRendering
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgShapeRendering
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `shape-rendering` attribute coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgShapeRendering] (unit level): the 4 canonical
 *   keywords collapse to two modes, blank and unknown resolve to null.
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class ShapeRenderingParserTest {
    // =========================================================================
    // parseSvgShapeRendering — pure coercion unit tests
    // =========================================================================

    @Test
    fun `auto and geometricPrecision coerce to GeometricPrecision`() {
        for (keyword in listOf("auto", "geometricPrecision")) {
            val result = parseSvgShapeRendering(raw = keyword)
            assertEquals(
                expected = ShapeRendering.GeometricPrecision,
                actual = result,
                message = "\"$keyword\" must coerce to ShapeRendering.GeometricPrecision; got $result",
            )
        }
    }

    @Test
    fun `optimizeSpeed and crispEdges coerce to CrispEdges`() {
        for (keyword in listOf("optimizeSpeed", "crispEdges")) {
            val result = parseSvgShapeRendering(raw = keyword)
            assertEquals(
                expected = ShapeRendering.CrispEdges,
                actual = result,
                message = "\"$keyword\" must coerce to ShapeRendering.CrispEdges; got $result",
            )
        }
    }

    @Test
    fun `blank input coerces to null`() {
        val result = parseSvgShapeRendering(raw = "")
        assertNull(
            actual = result,
            message = "blank shape-rendering must coerce to null (unset → inherits); got $result",
        )
    }

    @Test
    fun `unknown keyword coerces to null`() {
        val result = parseSvgShapeRendering(raw = "bogus-value")
        assertNull(
            actual = result,
            message = "an unknown shape-rendering keyword must coerce to null (unset); got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute is parsed and wired onto SvgRect.style
    // =========================================================================

    @Test
    fun `shape-rendering presentation attribute on a rect element is wired to style`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect x="0" y="0" width="10" height="10" shape-rendering="crispEdges"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child rect; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = ShapeRendering.CrispEdges,
                actual = style.shapeRendering,
                message =
                    "shape-rendering=\"crispEdges\" presentation attribute must coerce to CrispEdges " +
                        "and be wired onto SvgRect.style.shapeRendering; got ${style.shapeRendering}",
            )
        }

    // =========================================================================
    // End-to-end: style="" overrides presentation attribute
    // =========================================================================

    @Test
    fun `shape-rendering in a style attribute overrides the presentation attribute`() =
        runTest {
            // presentation attribute: shape-rendering="auto" (would coerce to GeometricPrecision)
            // style="" declaration: shape-rendering:crispEdges (wins, per CSS cascade)
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><rect x="0" y="0" width="10" height="10" """ +
                            """shape-rendering="auto" style="shape-rendering:crispEdges"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child rect; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = ShapeRendering.CrispEdges,
                actual = style.shapeRendering,
                message =
                    "style=\"shape-rendering:crispEdges\" must win over shape-rendering=\"auto\" " +
                        "presentation attribute; got ${style.shapeRendering}",
            )
        }
}
