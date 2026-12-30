package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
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
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.ReferenceResolution
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val (paint, issues) = resolve(d)
        assertTrue(issues.isEmpty(), "got $issues")
        val g = assertIs<ResolvedPaint.Linear>(paint)
        assertEquals(Point(0f, 0f), g.from)
        assertEquals(Point(1f, 0f), g.to)
        // OBJECT_BOUNDING_BOX: fractions map through the bbox affine.
        assertEquals(
            Affine.translate(10f, 20f) * Affine.scale(40f, 30f),
            g.transform,
        )
        assertEquals(SpreadMethod.PAD, g.spread)
        assertEquals(listOf(0f, 1f), g.stops.map { it.offset })
        assertEquals(TestColors.RED, g.stops[0].color)
        assertEquals(1f, g.alpha)
    }

    /** @covers SVG11.13.2.2.06 */
    @Test
    fun `userSpace percentages resolve against the viewport axes`() {
        val d =
            doc {
                linearGradient(
                    id = "g",
                    x1 = Length(50f, LengthUnit.PERCENT),
                    y1 = Length(50f, LengthUnit.PERCENT),
                    x2 = Length(150f, LengthUnit.USER),
                    y2 = Length(0f, LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(resolve(d).first)
        assertEquals(Point(100f, 50f), g.from, "50% of 200 / 50% of 100")
        assertEquals(Point(150f, 0f), g.to)
        assertEquals(Affine.identity(), g.transform)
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
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(resolve(d).first)
        assertEquals(Point(0f, 0f), g.from)
        assertEquals(Point(200f, 0f), g.to, "x2 defaults to 100% of the viewport width")
    }

    @Test
    fun `radial userSpace defaults centre on the viewport with the diagonal radius`() {
        // cx=cy=r default to 50%: of width, height, and the normalized
        // diagonal respectively when the units are user space.
        val d =
            doc {
                radialGradient(id = "g", gradientUnits = GradientUnits.USER_SPACE_ON_USE) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d).first)
        assertEquals(Point(100f, 50f), g.center)
        val diag = kotlin.math.sqrt((200f * 200f + 100f * 100f) / 2f)
        assertEquals(0.5f * diag, g.radius, absoluteTolerance = 1e-3f)
    }

    @Test
    fun `singular gradientTransform paints nothing with a warning`() {
        // matrix(0 0 0 0 0 0) parses but cannot be a shader local
        // matrix (not invertible); lenient fallback is transparent.
        val d =
            doc {
                linearGradient(id = "g", gradientTransform = Affine(0f, 0f, 0f, 0f, 0f, 0f)) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val (paint, issues) = resolve(d)
        assertEquals(ResolvedPaint.None, paint)
        assertEquals(Severity.Warning, issues.single().severity)
    }

    @Test
    fun `gradientTransform without a usable inverse paints nothing with a warning`() {
        val tooSmall = Affine.rotate(90f) * Affine.scale(1e-9f, 1e-9f)
        val tooFar = Affine.translate(3e38f, 0f) * Affine.scale(1e-3f, 1e-3f)
        for (transform in listOf(tooSmall, tooFar, Affine.scale(Float.POSITIVE_INFINITY, 1f))) {
            val d =
                doc {
                    linearGradient(id = "g", gradientTransform = transform, gradientUnits = GradientUnits.USER_SPACE_ON_USE) {
                        stop(0f, TestColors.RED)
                        stop(1f, TestColors.BLUE)
                    }
                }
            val (paint, issues) = resolve(d)
            assertEquals(ResolvedPaint.None, paint, "$transform")
            assertEquals(Severity.Warning, issues.single().severity)
        }
    }

    @Test
    fun `fr resolves to a focal radius on the resolved radial`() {
        val d =
            doc {
                radialGradient(
                    id = "g",
                    cx = Length(100f, LengthUnit.USER),
                    cy = Length(50f, LengthUnit.USER),
                    r = Length(40f, LengthUnit.USER),
                    fr = Length(10f, LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d).first)
        assertEquals(10f, g.focalRadius, "SVG2 fr lowers to the conical start radius")
    }

    @Test
    fun `fr defaults to zero`() {
        val d =
            doc {
                radialGradient(id = "g") {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d).first)
        assertEquals(0f, g.focalRadius)
    }

    @Test
    fun `gradientTransform composes after the units mapping`() {
        val d =
            doc {
                linearGradient(id = "g", gradientTransform = Affine.translate(5f, 0f)) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(resolve(d).first)
        assertEquals(
            Affine.translate(10f, 20f) * Affine.scale(40f, 30f) * Affine.translate(5f, 0f),
            g.transform,
        )
    }

    /** @covers SVG11.13.2.2.09 */
    @Test
    fun `href chain borrows stops and unset attributes`() {
        val d =
            doc {
                linearGradient(id = "base", x1 = Length(25f, LengthUnit.PERCENT)) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
                linearGradient(id = "g", href = "base", x2 = Length(0.75f, LengthUnit.USER))
            }
        val g = assertIs<ResolvedPaint.Linear>(resolve(d).first)
        assertEquals(2, g.stops.size, "stops borrowed from the base template")
        assertEquals(Point(0.25f, 0f), g.from, "x1 inherited from base")
        assertEquals(Point(0.75f, 0f), g.to, "own x2 wins")
    }

    /** @covers SVG11.13.2.3.01, SVG11.13.2.3.02, SVG11.13.2.3.05 */
    @Test
    fun `cross-type href borrows stops into a radial`() {
        val d =
            doc {
                linearGradient(id = "base") {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
                radialGradient(id = "g", href = "base")
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d).first)
        assertEquals(2, g.stops.size)
        assertEquals(Point(0.5f, 0.5f), g.center, "radial defaults 50%")
        assertEquals(0.5f, g.radius)
        assertNull(g.focal)
    }

    // ---- href chains -----------------------------------------------------------

    @Test
    fun `href cycles terminate and keep the attributes gathered so far`() {
        val d =
            doc {
                linearGradient(id = "a", href = "b") {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
                linearGradient(id = "b", href = "a")
            }
        val (paint, _) = resolve(d, refId = "a")
        assertIs<ResolvedPaint.Linear>(paint, "cycle must terminate, not recurse forever")
    }

    /** @covers SVG11.13.2.4.03 */
    @Test
    fun `zero stops resolve to None`() {
        val d = doc { linearGradient(id = "g") }
        assertEquals(ResolvedPaint.None, resolve(d).first)
    }

    /** @covers SVG11.13.2.4.04 */
    @Test
    fun `one stop resolves to a solid of that stop`() {
        val d = doc { linearGradient(id = "g") { stop(0.5f, TestColors.RED, opacity = 0.5f) } }
        val solid = assertIs<ResolvedPaint.Solid>(resolve(d, alpha = 0.5f).first)
        assertEquals(1f, solid.color.r)
        assertEquals(0.25f, solid.color.a, absoluteTolerance = 1e-6f, message = "stopOpacity × alpha")
    }

    // ---- spec edge cases -------------------------------------------------------

    /** @covers SVG11.13.2.2.08 */
    @Test
    fun `zero-length linear vector paints the last stop`() {
        val d =
            doc {
                linearGradient(
                    id = "g",
                    x1 = Length(0.4f, LengthUnit.USER),
                    y1 = Length(0.4f, LengthUnit.USER),
                    x2 = Length(0.4f, LengthUnit.USER),
                    y2 = Length(0.4f, LengthUnit.USER),
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val solid = assertIs<ResolvedPaint.Solid>(resolve(d).first)
        assertEquals(TestColors.BLUE, solid.color)
    }

    /** @covers SVG11.13.2.3.03, SVG11.13.2.3.04 */
    @Test
    fun `zero radius paints the last stop and negative radius paints nothing`() {
        val zero =
            doc {
                radialGradient(id = "g", r = Length(0f, LengthUnit.USER)) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        assertEquals(TestColors.BLUE, assertIs<ResolvedPaint.Solid>(resolve(zero).first).color)

        val negative =
            doc {
                radialGradient(id = "g", r = Length(-1f, LengthUnit.USER)) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val (paint, issues) = resolve(negative)
        assertEquals(ResolvedPaint.None, paint)
        assertTrue(issues.isNotEmpty(), "negative radius reports an issue")
    }

    @Test
    fun `stop opacity folds into the stop color alpha`() {
        val d =
            doc {
                linearGradient(id = "g") {
                    stop(0f, TestColors.RED, opacity = 0.5f)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(resolve(d).first)
        assertEquals(0.5f, g.stops[0].color.a)
        assertEquals(1f, g.stops[1].color.a)
    }

    /** @covers SVG11.13.2.3.06, SVG11.13.2.3.07 */
    @Test
    fun `focal point is null when it coincides with the center`() {
        val d =
            doc {
                radialGradient(
                    id = "g",
                    fx = Length(50f, LengthUnit.PERCENT),
                    fy = Length(50f, LengthUnit.PERCENT),
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        assertNull(assertIs<ResolvedPaint.Radial>(resolve(d).first).focal)
    }

    @Test
    fun `distinct focal point is carried`() {
        val d =
            doc {
                radialGradient(id = "g", fx = Length(10f, LengthUnit.PERCENT)) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d).first)
        assertEquals(Point(0.1f, 0.5f), g.focal.let(::assertNotNull))
    }

    @Test
    fun `missing reference resolves to None with a warning`() {
        val d = doc { }
        val (paint, issues) = resolve(d, refId = "nope")
        assertEquals(ResolvedPaint.None, paint)
        assertEquals(Severity.Warning, issues.single().severity)
    }

    @Test
    fun `reference to a non-gradient resolves to None with a warning`() {
        val d = doc { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "g") }
        val (paint, issues) = resolve(d)
        assertEquals(ResolvedPaint.None, paint)
        assertEquals(Severity.Warning, issues.single().severity)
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
                    r = Length(20f, LengthUnit.USER),
                    fr = Length(20f, LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        assertEquals(TestColors.BLUE, assertIs<ResolvedPaint.Solid>(resolve(d).first).color)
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
                    cx = Length(100f, LengthUnit.USER),
                    cy = Length(50f, LengthUnit.USER),
                    r = Length(20f, LengthUnit.USER),
                    fx = Length(70f, LengthUnit.USER),
                    fy = Length(50f, LengthUnit.USER),
                    fr = Length(20f, LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d).first)
        g.focal.let(::assertNotNull)
        assertEquals(g.radius, g.focalRadius, "fr == r is allowed when the focal is distinct")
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
                    x1 = Length(0.4f, LengthUnit.USER),
                    y1 = Length(0.4f, LengthUnit.USER),
                    x2 = Length(0.4f, LengthUnit.USER),
                    y2 = Length(0.4f, LengthUnit.USER),
                    gradientTransform = Affine.translate(5f, 0f),
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val solid = assertIs<ResolvedPaint.Solid>(resolve(d).first)
        assertEquals(TestColors.BLUE, solid.color)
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
                    x1 = Length(25f, LengthUnit.PERCENT), // 0.25 * 200 = 50
                    y1 = Length(60f, LengthUnit.USER), // 60
                    x2 = Length(175f, LengthUnit.USER), // 175
                    y2 = Length(80f, LengthUnit.PERCENT), // 0.80 * 100 = 80
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(resolve(d).first)
        assertEquals(Point(50f, 60f), g.from, "x1=25% of 200, y1=60 user")
        assertEquals(Point(175f, 80f), g.to, "x2=175 user, y2=80% of 100")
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
                    cx = Length(120f, LengthUnit.USER),
                    cy = Length(40f, LengthUnit.USER),
                    r = Length(30f, LengthUnit.USER),
                    fx = Length(110f, LengthUnit.USER),
                    fy = Length(35f, LengthUnit.USER),
                    fr = Length(8f, LengthUnit.USER),
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d).first)
        assertEquals(120f, g.center.x, absoluteTolerance = 1e-3f)
        assertEquals(40f, g.center.y, absoluteTolerance = 1e-3f)
        assertEquals(30f, g.radius, absoluteTolerance = 1e-3f)
        val focal = g.focal.let(::assertNotNull)
        assertEquals(110f, focal.x, absoluteTolerance = 1e-3f)
        assertEquals(35f, focal.y, absoluteTolerance = 1e-3f)
        assertEquals(8f, g.focalRadius, absoluteTolerance = 1e-3f)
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
                    cx = Length(20f, LengthUnit.PERCENT), // user space => 0.20 * 200 = 40
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                ) {
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
                radialGradient(id = "g", href = "base")
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d).first)
        assertEquals(40f, g.center.x, absoluteTolerance = 1e-3f, message = "cx inherited from base, not the 50% default")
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
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
                linearGradient(id = "b", href = "c", x1 = Length(30f, LengthUnit.USER))
                linearGradient(id = "c", x1 = Length(90f, LengthUnit.USER))
            }
        val g = assertIs<ResolvedPaint.Linear>(resolve(d, refId = "a").first)
        assertEquals(30f, g.from.x, absoluteTolerance = 1e-3f, message = "x1 from b (nearest), not c")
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
                    stop(0f, TestColors.RED)
                    stop(1f, TestColors.BLUE)
                }
            }
        val g = assertIs<ResolvedPaint.Linear>(resolve(d).first)
        assertEquals(2, g.stops.size, "stops inherited from the nearest stop-carrying ancestor")
        assertEquals(TestColors.RED, g.stops[0].color)
        assertEquals(TestColors.BLUE, g.stops[1].color)
    }

    @Test
    fun `a leaf with a gradient fill projects a Linear paint`() {
        val d =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    defs {
                        linearGradient(id = "g") {
                            stop(0f, TestColors.RED)
                            stop(1f, TestColors.BLUE)
                        }
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 100f,
                        height = 50f,
                        style = Style(fill = Paint.Ref("g")),
                    )
                }
            }
        val root = assertIs<Container>(VektorPipeline.renderTree(d).single())
        val leaf = assertIs<PathLike>(root.children.single())
        assertIs<ResolvedPaint.Linear>(leaf.fill)
    }

    /** A 200×100 viewBox doc holding [gradients], plus a probe rect. */
    private fun doc(block: context(ContainerScope) () -> Unit): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 200f, 100f)) { block() }
        }

    // (The source-guard test lives in jvmTest/PaintServersSourceGuardTest.kt:
    //  commonTest has no portable file reader and the plan forbids adding a new
    //  platform dependency for it, so it is placed in the JVM source set using
    //  java.io.File per the plan's fallback.)

    // ---- pipeline integration --------------------------------------------------

    private fun resolve(
        doc: SvgDocument,
        refId: String = "g",
        bounds: Rect = Rect(10f, 20f, 40f, 30f),
        alpha: Float = 1f,
    ): Pair<ResolvedPaint, List<SvgIssue>> {
        val issues = mutableListOf<SvgIssue>()
        val paint =
            PaintProjection.projectPaint(
                paint = Paint.Ref(refId),
                currentColor = TestColors.BLACK,
                alpha = alpha,
                bounds = bounds,
                references = ReferenceResolution(doc, emptySet(), { issues += it }),
            )
        return paint to issues
    }
}
