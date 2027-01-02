package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.ReferenceResolution
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * [PaintProjection.projectPaint] — `url(#id)` paint references lower
 * into renderer-ready [ResolvedPaint.Gradient] values: coordinate
 * resolution per gradientUnits, gradientTransform composition, `href`
 * template chains, and the spec's degenerate-case fallbacks.
 */
class GradientResolutionTest {
    /** @covers SVG11.13.2.2.05, SVG11.13.2.2.07 */
    @Test
    fun `linear OBB defaults resolve to the unit x axis with the bbox map`() {
        val d =
            doc {
                linearGradient(id = "g") {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val (paint, issues) = resolve(doc = d)
        assertTrue(actual = issues.isEmpty(), message = "got $issues")
        val g = assertIs<ResolvedPaint.Linear>(value = paint)
        assertEquals(expected = Point(x = 0f, y = 0f), actual = g.from)
        assertEquals(expected = Point(x = 1f, y = 0f), actual = g.to)
        // OBJECT_BOUNDING_BOX: fractions map through the bbox affine.
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 20f) * Affine.scale(sx = 40f, sy = 30f),
            actual = g.transform,
        )
        assertEquals(expected = SpreadMethod.PAD, actual = g.spread)
        assertEquals(expected = listOf(0f, 1f), actual = g.stops.map { it.offset })
        assertEquals(expected = TestColors.RED, actual = g.stops[0].color)
        assertEquals(expected = 1f, actual = g.alpha)
    }

    /** @covers SVG11.13.2.2.06 */
    @Test
    fun `userSpace percentages resolve against the viewport axes`() {
        val d =
            doc {
                linearGradient(
                    id = "g",
                    x1 = Length(value = 50f, unit = LengthUnit.PERCENT),
                    y1 = Length(value = 50f, unit = LengthUnit.PERCENT),
                    x2 = Length(value = 150f, unit = LengthUnit.USER),
                    y2 = Length(value = 0f, unit = LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d).first)
        assertEquals(expected = Point(x = 100f, y = 50f), actual = g.from, message = "50% of 200 / 50% of 100")
        assertEquals(expected = Point(x = 150f, y = 0f), actual = g.to)
        assertEquals(expected = Affine.identity(), actual = g.transform)
    }

    // ---- linear, units, transform ---------------------------------------------

    /** @covers SVG11.13.2.2.01, SVG11.13.2.2.02, SVG11.13.2.2.03, SVG11.13.2.2.04 */
    @Test
    fun `userSpace defaults are viewport percentages not user units`() {
        // Spec defaults are PERCENTAGES (x1=0% y1=0% x2=100% y2=0%):
        // in user space 100% is the viewport width, not one user unit.
        val d =
            doc {
                linearGradient(id = "g", gradientUnits = GradientUnits.USER_SPACE_ON_USE) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d).first)
        assertEquals(expected = Point(x = 0f, y = 0f), actual = g.from)
        assertEquals(
            expected = Point(x = 200f, y = 0f),
            actual = g.to,
            message = "x2 defaults to 100% of the viewport width",
        )
    }

    @Test
    fun `radial userSpace defaults centre on the viewport with the diagonal radius`() {
        // cx=cy=r default to 50%: of width, height, and the normalized
        // diagonal respectively when the units are user space.
        val d =
            doc {
                radialGradient(id = "g", gradientUnits = GradientUnits.USER_SPACE_ON_USE) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        assertEquals(expected = Point(x = 100f, y = 50f), actual = g.center)
        val diag = kotlin.math.sqrt(x = (200f * 200f + 100f * 100f) / 2f)
        assertEquals(expected = 0.5f * diag, actual = g.radius, absoluteTolerance = 1e-3f)
    }

    @Test
    fun `singular gradientTransform paints nothing with a warning`() {
        // matrix(0 0 0 0 0 0) parses but cannot be a shader local
        // matrix (not invertible); lenient fallback is transparent.
        val d =
            doc {
                linearGradient(id = "g", gradientTransform = Affine(a = 0f, b = 0f, c = 0f, d = 0f, e = 0f, f = 0f)) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val (paint, issues) = resolve(doc = d)
        assertEquals(expected = ResolvedPaint.None, actual = paint)
        assertEquals(expected = Severity.Warning, actual = issues.single().severity)
    }

    @Test
    fun `gradientTransform without a usable inverse paints nothing with a warning`() {
        val tooSmall = Affine.rotate(radians = 90f) * Affine.scale(sx = 1e-9f, sy = 1e-9f)
        val tooFar = Affine.translate(tx = 3e38f, ty = 0f) * Affine.scale(sx = 1e-3f, sy = 1e-3f)
        for (transform in listOf(tooSmall, tooFar, Affine.scale(sx = Float.POSITIVE_INFINITY, sy = 1f))) {
            val d =
                doc {
                    linearGradient(
                        id = "g",
                        gradientTransform = transform,
                        gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                    ) {
                        stop(offset = 0f, color = TestColors.RED)
                        stop(offset = 1f, color = TestColors.BLUE)
                    }
                }
            val (paint, issues) = resolve(doc = d)
            assertEquals(expected = ResolvedPaint.None, actual = paint, message = "$transform")
            assertEquals(expected = Severity.Warning, actual = issues.single().severity)
        }
    }

    @Test
    fun `fr resolves to a focal radius on the resolved radial`() {
        val d =
            doc {
                radialGradient(
                    id = "g",
                    cx = Length(value = 100f, unit = LengthUnit.USER),
                    cy = Length(value = 50f, unit = LengthUnit.USER),
                    r = Length(value = 40f, unit = LengthUnit.USER),
                    fr = Length(value = 10f, unit = LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        assertEquals(expected = 10f, actual = g.focalRadius, message = "SVG2 fr lowers to the conical start radius")
    }

    @Test
    fun `fr defaults to zero`() {
        val d =
            doc {
                radialGradient(id = "g") {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        assertEquals(expected = 0f, actual = g.focalRadius)
    }

    @Test
    fun `gradientTransform composes after the units mapping`() {
        val d =
            doc {
                linearGradient(id = "g", gradientTransform = Affine.translate(tx = 5f, ty = 0f)) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d).first)
        assertEquals(
            expected =
                Affine.translate(tx = 10f, ty = 20f) * Affine.scale(sx = 40f, sy = 30f) *
                    Affine.translate(tx = 5f, ty = 0f),
            actual = g.transform,
        )
    }

    /** @covers SVG11.13.2.2.09 */
    @Test
    fun `href chain borrows stops and unset attributes`() {
        val d =
            doc {
                linearGradient(id = "base", x1 = Length(value = 25f, unit = LengthUnit.PERCENT)) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
                linearGradient(id = "g", href = "base", x2 = Length(value = 0.75f, unit = LengthUnit.USER))
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d).first)
        assertEquals(expected = 2, actual = g.stops.size, message = "stops borrowed from the base template")
        assertEquals(expected = Point(x = 0.25f, y = 0f), actual = g.from, message = "x1 inherited from base")
        assertEquals(expected = Point(x = 0.75f, y = 0f), actual = g.to, message = "own x2 wins")
    }

    /** @covers SVG11.13.2.3.01, SVG11.13.2.3.02, SVG11.13.2.3.05 */
    @Test
    fun `cross-type href borrows stops into a radial`() {
        val d =
            doc {
                linearGradient(id = "base") {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
                radialGradient(id = "g", href = "base")
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        assertEquals(expected = 2, actual = g.stops.size)
        assertEquals(expected = Point(x = 0.5f, y = 0.5f), actual = g.center, message = "radial defaults 50%")
        assertEquals(expected = 0.5f, actual = g.radius)
        assertNull(actual = g.focal)
    }

    // ---- href chains -----------------------------------------------------------

    @Test
    fun `href cycles terminate and keep the attributes gathered so far`() {
        val d =
            doc {
                linearGradient(id = "a", href = "b") {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
                linearGradient(id = "b", href = "a")
            }
        val (paint, _) = resolve(doc = d, refId = "a")
        assertIs<ResolvedPaint.Linear>(value = paint, message = "cycle must terminate, not recurse forever")
    }

    /** @covers SVG11.13.2.4.03 */
    @Test
    fun `zero stops resolve to None`() {
        val d = doc { linearGradient(id = "g") }
        assertEquals(expected = ResolvedPaint.None, actual = resolve(doc = d).first)
    }

    /** @covers SVG11.13.2.4.04 */
    @Test
    fun `one stop resolves to a solid of that stop`() {
        val d = doc { linearGradient(id = "g") { stop(offset = 0.5f, color = TestColors.RED, opacity = 0.5f) } }
        val solid = assertIs<ResolvedPaint.Solid>(value = resolve(doc = d, alpha = 0.5f).first)
        assertEquals(expected = 1f, actual = solid.color.r)
        assertEquals(
            expected = 0.25f,
            actual = solid.color.a,
            absoluteTolerance = 1e-6f,
            message = "stopOpacity × alpha",
        )
    }

    // ---- spec edge cases -------------------------------------------------------

    /** @covers SVG11.13.2.2.08 */
    @Test
    fun `zero-length linear vector paints the last stop`() {
        val d =
            doc {
                linearGradient(
                    id = "g",
                    x1 = Length(value = 0.4f, unit = LengthUnit.USER),
                    y1 = Length(value = 0.4f, unit = LengthUnit.USER),
                    x2 = Length(value = 0.4f, unit = LengthUnit.USER),
                    y2 = Length(value = 0.4f, unit = LengthUnit.USER),
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val solid = assertIs<ResolvedPaint.Solid>(value = resolve(doc = d).first)
        assertEquals(expected = TestColors.BLUE, actual = solid.color)
    }

    /** @covers SVG11.13.2.3.03, SVG11.13.2.3.04 */
    @Test
    fun `zero radius paints the last stop and negative radius paints nothing`() {
        val zero =
            doc {
                radialGradient(id = "g", r = Length(value = 0f, unit = LengthUnit.USER)) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        assertEquals(
            expected = TestColors.BLUE,
            actual = assertIs<ResolvedPaint.Solid>(value = resolve(doc = zero).first).color,
        )

        val negative =
            doc {
                radialGradient(id = "g", r = Length(value = -1f, unit = LengthUnit.USER)) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val (paint, issues) = resolve(doc = negative)
        assertEquals(expected = ResolvedPaint.None, actual = paint)
        assertTrue(actual = issues.isNotEmpty(), message = "negative radius reports an issue")
    }

    @Test
    fun `stop opacity folds into the stop color alpha`() {
        val d =
            doc {
                linearGradient(id = "g") {
                    stop(offset = 0f, color = TestColors.RED, opacity = 0.5f)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d).first)
        assertEquals(expected = 0.5f, actual = g.stops[0].color.a)
        assertEquals(expected = 1f, actual = g.stops[1].color.a)
    }

    /** @covers SVG11.13.2.3.06, SVG11.13.2.3.07 */
    @Test
    fun `focal point is null when it coincides with the center`() {
        val d =
            doc {
                radialGradient(
                    id = "g",
                    fx = Length(value = 50f, unit = LengthUnit.PERCENT),
                    fy = Length(value = 50f, unit = LengthUnit.PERCENT),
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        assertNull(actual = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first).focal)
    }

    @Test
    fun `distinct focal point is carried`() {
        val d =
            doc {
                radialGradient(id = "g", fx = Length(value = 10f, unit = LengthUnit.PERCENT)) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        assertEquals(expected = Point(x = 0.1f, y = 0.5f), actual = g.focal.let(block = ::assertNotNull))
    }

    @Test
    fun `missing reference resolves to None with a warning`() {
        val d = doc { }
        val (paint, issues) = resolve(doc = d, refId = "nope")
        assertEquals(expected = ResolvedPaint.None, actual = paint)
        assertEquals(expected = Severity.Warning, actual = issues.single().severity)
    }

    @Test
    fun `reference to a non-gradient resolves to None with a warning`() {
        val d = doc { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "g") }
        val (paint, issues) = resolve(doc = d)
        assertEquals(expected = ResolvedPaint.None, actual = paint)
        assertEquals(expected = Severity.Warning, actual = issues.single().severity)
    }

    // ---- lenient corners -------------------------------------------------------

    @Test
    fun `coincident focal and end circle without focal point paints the last stop`() {
        // fr == r and no fx/fy => focal == null && focalRadius == radius: the
        // concentric-equal-circle degeneracy, currently at PaintServers.kt:180,
        // pads everything with the last stop. Must move into resolveRadial.
        val d =
            doc {
                radialGradient(
                    id = "g",
                    r = Length(value = 20f, unit = LengthUnit.USER),
                    fr = Length(value = 20f, unit = LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        assertEquals(
            expected = TestColors.BLUE,
            actual = assertIs<ResolvedPaint.Solid>(value = resolve(doc = d).first).color,
        )
    }

    @Test
    fun `distinct focal with focal radius equal to outer radius still gradients`() {
        // fr == r but a DISTINCT focal (focal != center) => focal != null, so the
        // coincident-circle guard (which checks focal == null) does NOT fire. Pins
        // that the degeneracy condition is `focal == null && focalRadius == radius`,
        // not merely `focalRadius == radius`.
        val d =
            doc {
                radialGradient(
                    id = "g",
                    cx = Length(value = 100f, unit = LengthUnit.USER),
                    cy = Length(value = 50f, unit = LengthUnit.USER),
                    r = Length(value = 20f, unit = LengthUnit.USER),
                    fx = Length(value = 70f, unit = LengthUnit.USER),
                    fy = Length(value = 50f, unit = LengthUnit.USER),
                    fr = Length(value = 20f, unit = LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        g.focal.let(block = ::assertNotNull)
        assertEquals(
            expected = g.radius,
            actual = g.focalRadius,
            message = "fr == r is allowed when the focal is distinct",
        )
    }

    // ---- characterization: degeneracy beside geometry -----------------
    // These pin behaviour the resolvePaintServer decomposition (criteria 1-3) must
    // preserve at the new per-type seams. They pass against the pre-refactor code
    // (current behaviour) and guard the GREEN move of degeneracy + geometry onto
    // the GradientTemplate members. They fill the gaps the existing suite leaves;
    // they do not duplicate an existing assertion.

    @Test
    fun `zero-length vector after gradientTransform still uses pre-transform geometry`() {
        // x1==x2 && y1==y2 (a zero-length local vector) plus a non-identity
        // gradientTransform. The from == to degeneracy is evaluated on the resolved
        // LOCAL endpoints, independent of `transform`, so it must still collapse to
        // the last stop. Guards against the move checking the post-transform points.
        val d =
            doc {
                linearGradient(
                    id = "g",
                    x1 = Length(value = 0.4f, unit = LengthUnit.USER),
                    y1 = Length(value = 0.4f, unit = LengthUnit.USER),
                    x2 = Length(value = 0.4f, unit = LengthUnit.USER),
                    y2 = Length(value = 0.4f, unit = LengthUnit.USER),
                    gradientTransform = Affine.translate(tx = 5f, ty = 0f),
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val solid = assertIs<ResolvedPaint.Solid>(value = resolve(doc = d).first)
        assertEquals(expected = TestColors.BLUE, actual = solid.color)
    }

    @Test
    fun `linear userSpace non-default vector resolves both endpoints`() {
        // All four endpoints set distinctly in user space, mixing PERCENT and USER,
        // so x uses refW (200) and y uses refH (100). Pins that resolveLinear reads
        // the right per-axis refs at the new seam, independent of the OBB defaults.
        val d =
            doc {
                linearGradient(
                    id = "g",
                    x1 = Length(value = 25f, unit = LengthUnit.PERCENT), // 0.25 * 200 = 50
                    y1 = Length(value = 60f, unit = LengthUnit.USER), // 60
                    x2 = Length(value = 175f, unit = LengthUnit.USER), // 175
                    y2 = Length(value = 80f, unit = LengthUnit.PERCENT), // 0.80 * 100 = 80
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d).first)
        assertEquals(expected = Point(x = 50f, y = 60f), actual = g.from, message = "x1=25% of 200, y1=60 user")
        assertEquals(expected = Point(x = 175f, y = 80f), actual = g.to, message = "x2=175 user, y2=80% of 100")
    }

    @Test
    fun `radial userSpace resolves center radius and distinct focal together`() {
        // The full radial geometry path in one test: center (refW/refH), radius
        // (refDiag), distinct focal, and fr. Pins that resolveRadial reads each
        // with the correct ref after the move. focal is distinct from center and
        // fr != r, so no degeneracy fires.
        val d =
            doc {
                radialGradient(
                    id = "g",
                    cx = Length(value = 120f, unit = LengthUnit.USER),
                    cy = Length(value = 40f, unit = LengthUnit.USER),
                    r = Length(value = 30f, unit = LengthUnit.USER),
                    fx = Length(value = 110f, unit = LengthUnit.USER),
                    fy = Length(value = 35f, unit = LengthUnit.USER),
                    fr = Length(value = 8f, unit = LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        assertEquals(expected = 120f, actual = g.center.x, absoluteTolerance = 1e-3f)
        assertEquals(expected = 40f, actual = g.center.y, absoluteTolerance = 1e-3f)
        assertEquals(expected = 30f, actual = g.radius, absoluteTolerance = 1e-3f)
        val focal = g.focal.let(block = ::assertNotNull)
        assertEquals(expected = 110f, actual = focal.x, absoluteTolerance = 1e-3f)
        assertEquals(expected = 35f, actual = focal.y, absoluteTolerance = 1e-3f)
        assertEquals(expected = 8f, actual = g.focalRadius, absoluteTolerance = 1e-3f)
    }

    // ---- characterization: geometry at the per-type member ------------

    @Test
    fun `radial geometry inherits only from same-type radial ancestors via href`() {
        // A radial whose cx is unset inherits cx from a same-type radial ancestor
        // through the href chain (not the 50% default). Distinct from the existing
        // linear href test and the cross-type test (which only borrows stops).
        val d =
            doc {
                radialGradient(
                    id = "base",
                    cx = Length(value = 20f, unit = LengthUnit.PERCENT), // user space => 0.20 * 200 = 40
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
                radialGradient(id = "g", href = "base")
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d).first)
        assertEquals(
            expected = 40f,
            actual = g.center.x,
            absoluteTolerance = 1e-3f,
            message = "cx inherited from base, not the 50% default",
        )
    }

    @Test
    fun `first-set-wins across a three-link href chain`() {
        // a -> b -> c, all linear, with x1 set on both b and c but unset on the
        // head a. Nearest-wins must pick b's value, not c's. Pins the accumulator's
        // first-set-wins ordering across more than two links.
        val d =
            doc {
                linearGradient(
                    id = "a",
                    href = "b",
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
                linearGradient(id = "b", href = "c", x1 = Length(value = 30f, unit = LengthUnit.USER))
                linearGradient(id = "c", x1 = Length(value = 90f, unit = LengthUnit.USER))
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d, refId = "a").first)
        assertEquals(
            expected = 30f,
            actual = g.from.x,
            absoluteTolerance = 1e-3f,
            message = "x1 from b (nearest), not c",
        )
    }

    // ---- characterization: href inheritance survives the accumulator --

    @Test
    fun `accumulator preserves stop inheritance from the nearest stop-carrying ancestor`() {
        // g (no stops) -> mid (no stops) -> base (stops). The resolved gradient
        // must carry base's two stops. Confirms shared.stops first-set-wins is
        // intact after the accumulator rewrite.
        val d =
            doc {
                linearGradient(id = "g", href = "mid")
                linearGradient(id = "mid", href = "base")
                linearGradient(id = "base") {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(value = resolve(doc = d).first)
        assertEquals(
            expected = 2,
            actual = g.stops.size,
            message = "stops inherited from the nearest stop-carrying ancestor",
        )
        assertEquals(expected = TestColors.RED, actual = g.stops[0].color)
        assertEquals(expected = TestColors.BLUE, actual = g.stops[1].color)
    }

    @Test
    fun `a leaf with a gradient fill projects a Linear paint`() {
        val d =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                    defs {
                        linearGradient(id = "g") {
                            stop(offset = 0f, color = TestColors.RED)
                            stop(offset = 1f, color = TestColors.BLUE)
                        }
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 100f,
                        height = 50f,
                        style = Style(fill = Paint.Ref(id = "g")),
                    )
                }
            }
        val root = assertIs<Container>(value = VektorPipeline.renderTree(document = d).single())
        val leaf = assertIs<PathLike>(value = root.children.single())
        assertIs<ResolvedPaint.Linear>(value = leaf.fill)
    }

    /** A 200×100 viewBox doc holding [gradients], plus a probe rect. */
    private fun doc(block: context(ContainerScope) () -> Unit): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) { block() }
        }

    // (The source-guard test lives in jvmTest/PaintServersSourceGuardTest.kt:
    //  commonTest has no portable file reader and the plan forbids adding a new
    //  platform dependency for it, so it is placed in the JVM source set using
    //  java.io.File per the plan's fallback.)

    // ---- pipeline integration --------------------------------------------------

    private fun resolve(
        doc: SvgDocument,
        refId: String = "g",
        bounds: Rect = Rect(x = 10f, y = 20f, width = 40f, height = 30f),
        alpha: Float = 1f,
    ): Pair<ResolvedPaint, List<SvgIssue>> {
        val issues = mutableListOf<SvgIssue>()
        val paint =
            PaintProjection.projectPaint(
                paint = Paint.Ref(id = refId),
                currentColor = TestColors.BLACK,
                alpha = alpha,
                bounds = bounds,
                references = ReferenceResolution(doc = doc, visited = emptySet(), onIssue = { issues += it }),
            )
        return paint to issues
    }
}
