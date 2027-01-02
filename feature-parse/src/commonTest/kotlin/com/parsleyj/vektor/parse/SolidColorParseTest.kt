package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Tests for `<solidColor>` paint server.
 *
 * Specifies that:
 *  1. [parseSolidColor] reads `solid-color` + `solid-opacity` (mirroring parseStop).
 *  2. The paint owner (`PaintProjection`) resolves `SvgSolidColor` to
 *     `Solid(color × opacity × alpha)`.
 *  3. `solid-color="currentColor"` substitutes the reference-site `color`.
 */
class SolidColorParseTest {
    // -------------------------------------------------------------------------
    // T1 — solid-color + solid-opacity are parsed onto SvgSolidColor
    // -------------------------------------------------------------------------

    /**
     * `<solidColor id="c" solid-color="red" solid-opacity="0.5"/>` must parse to an
     * [SvgSolidColor] carrying `solidColor = Color.Resolved(1, 0, 0, 1)` and
     * `solidOpacity = 0.5`.
     */
    @Test
    fun `solidColor parses solid-color and solid-opacity attributes`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><defs><solidColor id="c" solid-color="red" solid-opacity="0.5"/></defs></svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val sc = assertIs<SvgSolidColor>(value = defs.children.single())
            assertEquals(expected = "c", actual = sc.id, message = "id must be parsed")
            val color = assertIs<Color.Resolved>(value = sc.solidColor)
            assertEquals(expected = 1f, actual = color.r, message = "solid-color=red: r must be 1")
            assertEquals(expected = 0f, actual = color.g, message = "solid-color=red: g must be 0")
            assertEquals(expected = 0f, actual = color.b, message = "solid-color=red: b must be 0")
            assertEquals(expected = 0.5f, actual = sc.solidOpacity, message = "solid-opacity must be 0.5")
        }

    // -------------------------------------------------------------------------
    // T2 — url(#solidColor) resolves to ResolvedPaint.Solid (with alpha folding)
    // -------------------------------------------------------------------------

    /**
     * A `<rect fill="url(#c)">` referencing the solidColor above must project to
     * a [ResolvedPaint.Solid] whose alpha is `solidOpacity × fillOpacity = 0.5 × 1 = 0.5`.
     */
    @Test
    fun `fill url referencing solidColor resolves to a Solid paint with folded alpha`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<defs><solidColor id="c" solid-color="red" solid-opacity="0.5"/></defs>""" +
                            """<rect x="10" y="10" width="30" height="20" fill="url(#c)"/>""" +
                            """</svg>""",
                )
            val svgRoot = extractSvgRoot(tree = ProjectAssembly.pipeline().renderTree(document = result.doc))
            val leaf = extractPathLike(container = svgRoot)
            val fill =
                when (val f = leaf.fill) {
                    is ResolvedPaint.Solid -> f

                    ResolvedPaint.None,
                    is ResolvedPaint.Linear,
                    is ResolvedPaint.Radial,
                    is ResolvedPaint.Pattern,
                    -> fail(message = "expected ResolvedPaint.Solid for fill=url(#c), got $f")
                }
            assertEquals(expected = 1f, actual = fill.color.r, message = "resolved fill color: r must be 1 (red)")
            assertEquals(expected = 0f, actual = fill.color.g, message = "resolved fill color: g must be 0")
            assertEquals(expected = 0f, actual = fill.color.b, message = "resolved fill color: b must be 0")
            assertEquals(
                expected = 0.5f,
                actual = fill.color.a,
                message = "resolved fill alpha must be solidOpacity(0.5) × fillOpacity(1.0) = 0.5",
            )
        }

    // -------------------------------------------------------------------------
    // T3a — solid-color's OWN alpha is MULTIPLIED (not replaced) by solid-opacity
    // -------------------------------------------------------------------------

    /**
     * `<solidColor solid-color="#ff000080" solid-opacity="0.5"/>` carries
     * `solidColor = Color.Resolved(1, 0, 0, 0.5)` (alpha ≈ 0.502 from 0x80/255)
     * and `solidOpacity = 0.5`. When referenced as fill (fill-opacity = 1),
     * the resolved alpha must be `colorAlpha × solidOpacity × fillOpacity
     * ≈ 0.502 × 0.5 × 1 ≈ 0.251`.
     *
     * The pre-fix code did `.copy(a = solidOpacity * alpha)` — REPLACING the
     * color's own alpha with 0.5 × 1 = 0.5. Correct behaviour multiplies all
     * three: 0.502 × 0.5 ≈ 0.251.
     */
    @Test
    fun `solidColor with semi-transparent color multiplies color alpha by solid-opacity`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<defs><solidColor id="t" solid-color="#ff000080" solid-opacity="0.5"/></defs>""" +
                            """<rect x="10" y="10" width="30" height="20" fill="url(#t)"/>""" +
                            """</svg>""",
                )
            val svgRoot = extractSvgRoot(tree = ProjectAssembly.pipeline().renderTree(document = result.doc))
            val leaf = extractPathLike(container = svgRoot)
            val fill =
                when (val f = leaf.fill) {
                    is ResolvedPaint.Solid -> f

                    ResolvedPaint.None,
                    is ResolvedPaint.Linear,
                    is ResolvedPaint.Radial,
                    is ResolvedPaint.Pattern,
                    -> fail(message = "expected ResolvedPaint.Solid for fill=url(#t), got $f")
                }
            assertEquals(expected = 1f, actual = fill.color.r, message = "solid-color=#ff000080: r must be 1")
            assertEquals(expected = 0f, actual = fill.color.g, message = "solid-color=#ff000080: g must be 0")
            assertEquals(expected = 0f, actual = fill.color.b, message = "solid-color=#ff000080: b must be 0")
            // color alpha ≈ 0x80/255 ≈ 0.502; × solid-opacity 0.5 ≈ 0.251
            assertTrue(
                actual = fill.color.a in 0.24f..0.26f,
                message = "resolved alpha must be color.a(≈0.502) × solidOpacity(0.5) ≈ 0.251, got ${fill.color.a}",
            )
        }

    // -------------------------------------------------------------------------
    // T3 — solid-color="currentColor" substitutes the reference-site color
    // -------------------------------------------------------------------------

    /**
     * When `solid-color="currentColor"`, the resolved paint must take the `color`
     * property from the ELEMENT referencing the solidColor (the `<rect>` site), not
     * from any ancestor of the `<solidColor>` element itself.
     */
    @Test
    fun `solid-color currentColor resolves to the reference site color`() =
        runTest {
            // The rect has color="blue" at the reference site; solid-color="currentColor"
            // must resolve to blue (r=0, g=0, b=1).
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<defs><solidColor id="cc" solid-color="currentColor"/></defs>""" +
                            """<rect x="0" y="0" width="50" height="50" fill="url(#cc)" color="blue"/>""" +
                            """</svg>""",
                )
            val svgRoot = extractSvgRoot(tree = ProjectAssembly.pipeline().renderTree(document = result.doc))
            val leaf = extractPathLike(container = svgRoot)
            val fill =
                when (val f = leaf.fill) {
                    is ResolvedPaint.Solid -> f

                    ResolvedPaint.None,
                    is ResolvedPaint.Linear,
                    is ResolvedPaint.Radial,
                    is ResolvedPaint.Pattern,
                    -> fail(message = "expected ResolvedPaint.Solid for fill=url(#cc), got $f")
                }
            assertEquals(expected = 0f, actual = fill.color.r, message = "currentColor=blue: r must be 0")
            assertEquals(expected = 0f, actual = fill.color.g, message = "currentColor=blue: g must be 0")
            assertEquals(expected = 1f, actual = fill.color.b, message = "currentColor=blue: b must be 1")
        }
}

// ---------------------------------------------------------------------------
// Private helpers (file-level per no-local-fun rule)
// ---------------------------------------------------------------------------

private fun extractSvgRoot(tree: List<Renderable>): Container =
    when (val root = tree.single()) {
        is Container -> root

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail(message = "expected a Container at the root, got ${root::class.simpleName}")
    }

private fun extractPathLike(container: Container): PathLike {
    // Defs projects to zero children; the rect is the only child in the root.
    val leaf = container.children.single()
    return when (leaf) {
        is PathLike -> leaf

        is Container,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail(message = "expected a PathLike for the rect, got ${leaf::class.simpleName}")
    }
}
