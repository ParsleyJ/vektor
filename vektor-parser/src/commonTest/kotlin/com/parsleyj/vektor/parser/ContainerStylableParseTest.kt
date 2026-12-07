package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Characterization pins for issue #36: the `readCommonStylable` +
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
                VektorParser.parse("""<svg><g id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></g></svg>""")
            val g =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("x", g.id)
            assertEquals<Paint?>(Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), g.style.fill)
            assertEquals(Affine.translate(10f, 0f), g.transform)
            assertEquals(1, g.children.size)
            assertIs<SvgRect>(g.children.single())
        }

    @Test
    fun `defs wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><defs id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></defs></svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("x", defs.id)
            assertEquals<Paint?>(Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), defs.style.fill)
            assertEquals(Affine.translate(10f, 0f), defs.transform)
            assertEquals(1, defs.children.size)
            assertIs<SvgRect>(defs.children.single())
        }

    @Test
    fun `symbol wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><symbol id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></symbol></svg>""",
                )
            val symbol =
                assertIs<SvgSymbol>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("x", symbol.id)
            assertEquals<Paint?>(Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), symbol.style.fill)
            assertEquals(Affine.translate(10f, 0f), symbol.transform)
            assertEquals(1, symbol.children.size)
            assertIs<SvgRect>(symbol.children.single())
        }

    @Test
    fun `clipPath wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><clipPath id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></clipPath></svg>""",
                )
            val clip =
                assertIs<SvgClipPath>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("x", clip.id)
            assertEquals<Paint?>(Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), clip.style.fill)
            assertEquals(Affine.translate(10f, 0f), clip.transform)
            assertEquals(1, clip.children.size)
            assertIs<SvgRect>(clip.children.single())
        }

    @Test
    fun `root svg wires id style transform identically with one child`() =
        runTest {
            val result =
                VektorParser.parse("""<svg id="x" fill="#f00" transform="translate(10)"><rect width="1" height="1"/></svg>""")
            val root = result.doc.root
            assertEquals("x", root.id)
            assertEquals<Paint?>(Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), root.style.fill)
            assertEquals(Affine.translate(10f, 0f), root.transform)
            assertEquals(1, root.children.size)
            assertIs<SvgRect>(root.children.single())
        }

    // --- Pin B: issue ORDERING on a doubly-malformed element is unchanged ---

    @Test
    fun `svg with bad viewBox and bad transform warns in that order`() =
        runTest {
            // parseSvg reads viewBox BEFORE transform, so the two warn-capable
            // reads must surface in [viewBox, transform] order.
            val result = VektorParser.parse("""<svg viewBox="bad" transform="oops("><rect width="1" height="1"/></svg>""")
            val warnings = result.issues.filter { it.severity == Severity.Warning }
            assertEquals(2, warnings.size, "expected exactly two warnings; got ${result.issues}")
            assertEquals(
                """could not parse viewBox="bad"; treating as unset""",
                warnings[0].message,
            )
            assertEquals(
                """could not parse transform="oops("; ignoring the attribute""",
                warnings[1].message,
            )
        }

    @Test
    fun `rect with negative size and bad transform warns width then height then transform`() =
        runTest {
            // parseRect emits warnIfNegative(width), warnIfNegative(height) BEFORE
            // the transform read, so the order is [width, height, transform].
            // The negative-size messages quote the AUTHORED text (`-1`), not the
            // parsed Float: Float.toString is target-dependent (JVM `-1.0` vs
            // Kotlin/JS `-1`), so echoing the number made this pin JVM-only (#316).
            val result = VektorParser.parse("""<svg><rect width="-1" height="-1" transform="oops("/></svg>""")
            val warnings = result.issues.filter { it.severity == Severity.Warning }
            assertEquals(3, warnings.size, "expected exactly three warnings; got ${result.issues}")
            assertEquals("""negative width="-1"; element will not render""", warnings[0].message)
            assertEquals("""negative height="-1"; element will not render""", warnings[1].message)
            assertEquals(
                """could not parse transform="oops("; ignoring the attribute""",
                warnings[2].message,
            )
        }

    // --- Pin C: clipPath `id` move is unobservable (THE flagged case) ------

    @Test
    fun `clipPath reads id units transform and one child together`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><clipPath id="cp" clipPathUnits="objectBoundingBox" transform="translate(5)">""" +
                        """<rect width="1" height="1"/></clipPath></svg>""",
                )
            val clip =
                assertIs<SvgClipPath>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("cp", clip.id)
            assertEquals(ClipPathUnits.OBJECT_BOUNDING_BOX, clip.clipPathUnits)
            assertEquals(Affine.translate(5f, 0f), clip.transform)
            assertEquals(1, clip.children.size)
            assertIs<SvgRect>(clip.children.single())
        }

    @Test
    fun `clipPath with bad units and bad transform warns units then transform and keeps id`() =
        runTest {
            // The flagged ordering case: id is the only read that moves (after
            // clipPathUnits) under the refactor, but readIdAttr never warns, so
            // the warn-capable sequence stays [clipPathUnits, transform] and the
            // id value is still produced. This pin would go RED if the refactor
            // reordered a warn-capable read or dropped the id read.
            val result = VektorParser.parse("""<svg><clipPath id="cp" clipPathUnits="bogus" transform="oops("/></svg>""")
            val clip =
                assertIs<SvgClipPath>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("cp", clip.id)
            val warnings = result.issues.filter { it.severity == Severity.Warning }
            assertEquals(2, warnings.size, "expected exactly two warnings; got ${result.issues}")
            assertEquals(
                """could not parse clipPathUnits="bogus"; treating as unset""",
                warnings[0].message,
            )
            assertEquals(
                """could not parse transform="oops("; ignoring the attribute""",
                warnings[1].message,
            )
        }

    // --- Pin D: self-close vs empty container parity -----------------------

    @Test
    fun `self-close and empty symbol and clipPath parse with no children`() =
        runTest {
            // parseContainer owns the selfClose -> emptyList() branch for all five
            // containers after the refactor; GroupParseTest already pins <g>, so
            // this extends the same parity to symbol and clipPath.
            val result = VektorParser.parse("""<svg><symbol/><symbol></symbol><clipPath/><clipPath></clipPath></svg>""")
            val children = result.doc.root.children
            assertEquals(4, children.size)
            assertEquals(0, assertIs<SvgSymbol>(children[0]).children.size)
            assertEquals(0, assertIs<SvgSymbol>(children[1]).children.size)
            assertEquals(0, assertIs<SvgClipPath>(children[2]).children.size)
            assertEquals(0, assertIs<SvgClipPath>(children[3]).children.size)
        }
}
