package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Characterization pins: the `readCommonStylable` +
 * `parseContainer` extraction is a behaviour-preserving refactor of the
 * per-handler id/style/transform read sequence and the five container
 * bodies (`<svg>`/`<g>`/`<defs>`/`<symbol>`/`<clipPath>`).
 *
 * These pins lock the EXACT CURRENT observable behaviour so the refactor
 * provably cannot drift: they pass on the pre-refactor code and must stay
 * green through it. They cover the §3/§4 read-ordering and self-close gaps
 * the existing suite does not already assert.
 */
class ContainerStylableParseTest {
    // --- Pin A: id/style/transform parity across all five containers -------

    @Test
    fun `g wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></g></svg>""",
                )
            val g =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "x", actual = g.id)
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                actual = g.style.fill,
            )
            assertEquals(expected = Affine.translate(tx = 10f, ty = 0f), actual = g.transform)
            assertEquals(expected = 1, actual = g.children.size)
            assertIs<SvgRect>(value = g.children.single())
        }

    @Test
    fun `defs wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><defs id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></defs></svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "x", actual = defs.id)
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                actual = defs.style.fill,
            )
            assertEquals(expected = Affine.translate(tx = 10f, ty = 0f), actual = defs.transform)
            assertEquals(expected = 1, actual = defs.children.size)
            assertIs<SvgRect>(value = defs.children.single())
        }

    @Test
    fun `symbol wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><symbol id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></symbol></svg>""",
                )
            val symbol =
                assertIs<SvgSymbol>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "x", actual = symbol.id)
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                actual = symbol.style.fill,
            )
            assertEquals(expected = Affine.translate(tx = 10f, ty = 0f), actual = symbol.transform)
            assertEquals(expected = 1, actual = symbol.children.size)
            assertIs<SvgRect>(value = symbol.children.single())
        }

    @Test
    fun `clipPath wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><clipPath id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></clipPath></svg>""",
                )
            val clip =
                assertIs<SvgClipPath>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "x", actual = clip.id)
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                actual = clip.style.fill,
            )
            assertEquals(expected = Affine.translate(tx = 10f, ty = 0f), actual = clip.transform)
            assertEquals(expected = 1, actual = clip.children.size)
            assertIs<SvgRect>(value = clip.children.single())
        }

    @Test
    fun `root svg wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></svg>""",
                )
            val root = result.doc.root
            assertEquals(expected = "x", actual = root.id)
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                actual = root.style.fill,
            )
            assertEquals(expected = Affine.translate(tx = 10f, ty = 0f), actual = root.transform)
            assertEquals(expected = 1, actual = root.children.size)
            assertIs<SvgRect>(value = root.children.single())
        }

    // --- Pin B: issue ORDERING on a doubly-malformed element is unchanged ---

    @Test
    fun `svg with bad viewBox and bad transform warns in that order`() =
        runTest {
            // parseSvg reads viewBox BEFORE transform, so the two warn-capable
            // reads must surface in [viewBox, transform] order.
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="bad" transform="oops("><rect width="1" height="1"/></svg>""",
                )
            val warnings = result.issues.filter { it.severity == Severity.Warning }
            assertEquals(
                expected = 2,
                actual = warnings.size,
                message = "expected exactly two warnings; got ${result.issues}",
            )
            assertEquals(
                expected = """could not parse viewBox="bad"; treating as unset""",
                actual = warnings[0].message,
            )
            assertEquals(
                expected = """could not parse transform="oops("; ignoring the attribute""",
                actual = warnings[1].message,
            )
        }

    @Test
    fun `rect with negative size and bad transform warns width then height then transform`() =
        runTest {
            // parseRect emits warnIfNegative(width), warnIfNegative(height) BEFORE
            // the transform read, so the order is [width, height, transform].
            // The negative-size messages quote the AUTHORED text (`-1`), not the
            // parsed Float: Float.toString is target-dependent (JVM `-1.0` vs
            // Kotlin/JS `-1`), so echoing the number made this pin JVM-only.
            val result = VektorParser.parse(xml = """<svg><rect width="-1" height="-1" transform="oops("/></svg>""")
            val warnings = result.issues.filter { it.severity == Severity.Warning }
            assertEquals(
                expected = 3,
                actual = warnings.size,
                message = "expected exactly three warnings; got ${result.issues}",
            )
            assertEquals(expected = """negative width="-1"; element will not render""", actual = warnings[0].message)
            assertEquals(expected = """negative height="-1"; element will not render""", actual = warnings[1].message)
            assertEquals(
                expected = """could not parse transform="oops("; ignoring the attribute""",
                actual = warnings[2].message,
            )
        }

    // --- Pin C: clipPath `id` move is unobservable (THE flagged case) ------

    @Test
    fun `clipPath reads id units transform and one child together`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><clipPath id="cp" clipPathUnits="objectBoundingBox" transform="translate(5)">""" +
                            """<rect width="1" height="1"/></clipPath></svg>""",
                )
            val clip =
                assertIs<SvgClipPath>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "cp", actual = clip.id)
            assertEquals(expected = ClipPathUnits.OBJECT_BOUNDING_BOX, actual = clip.clipPathUnits)
            assertEquals(expected = Affine.translate(tx = 5f, ty = 0f), actual = clip.transform)
            assertEquals(expected = 1, actual = clip.children.size)
            assertIs<SvgRect>(value = clip.children.single())
        }

    @Test
    fun `clipPath with bad units and bad transform warns units then transform and keeps id`() =
        runTest {
            // The flagged ordering case: id is the only read that moves (after
            // clipPathUnits) under the refactor, but readIdAttr never warns, so
            // the warn-capable sequence stays [clipPathUnits, transform] and the
            // id value is still produced. This pin would go RED if the refactor
            // reordered a warn-capable read or dropped the id read.
            val result =
                VektorParser.parse(
                    xml = """<svg><clipPath id="cp" clipPathUnits="bogus" transform="oops("/></svg>""",
                )
            val clip =
                assertIs<SvgClipPath>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "cp", actual = clip.id)
            val warnings = result.issues.filter { it.severity == Severity.Warning }
            assertEquals(
                expected = 2,
                actual = warnings.size,
                message = "expected exactly two warnings; got ${result.issues}",
            )
            assertEquals(
                expected = """could not parse clipPathUnits="bogus"; treating as unset""",
                actual = warnings[0].message,
            )
            assertEquals(
                expected = """could not parse transform="oops("; ignoring the attribute""",
                actual = warnings[1].message,
            )
        }

    // --- Pin D: self-close vs empty container parity -----------------------

    @Test
    fun `self-close and empty symbol and clipPath parse with no children`() =
        runTest {
            // parseContainer owns the selfClose -> emptyList() branch for all five
            // containers after the refactor; GroupParseTest already pins <g>, so
            // this extends the same parity to symbol and clipPath.
            val result =
                VektorParser.parse(
                    xml = """<svg><symbol/><symbol></symbol><clipPath/><clipPath></clipPath></svg>""",
                )
            val children = result.doc.root.children
            assertEquals(expected = 4, actual = children.size)
            assertEquals(expected = 0, actual = assertIs<SvgSymbol>(value = children[0]).children.size)
            assertEquals(expected = 0, actual = assertIs<SvgSymbol>(value = children[1]).children.size)
            assertEquals(expected = 0, actual = assertIs<SvgClipPath>(value = children[2]).children.size)
            assertEquals(expected = 0, actual = assertIs<SvgClipPath>(value = children[3]).children.size)
        }
}
