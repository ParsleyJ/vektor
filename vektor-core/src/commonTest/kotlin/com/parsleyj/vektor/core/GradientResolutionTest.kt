package com.parsleyj.vektor.core

import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [resolvePaintServer] — `url(#id)` paint references lower
 * into renderer-ready [ResolvedPaint.Gradient] values: coordinate
 * resolution per gradientUnits, gradientTransform composition, `href`
 * template chains, and the spec's degenerate-case fallbacks.
 */
class GradientResolutionTest {
    /** A 200×100 viewBox doc holding [gradients], plus a probe rect. */
    private fun doc(block: ContainerScope.() -> Unit): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 200f, 100f)) { block() }
        }

    private fun resolve(
        doc: SvgDocument,
        refId: String = "g",
        bounds: Rect = Rect(10f, 20f, 40f, 30f),
        alpha: Float = 1f,
    ): Pair<ResolvedPaint, List<SvgIssue>> {
        val issues = mutableListOf<SvgIssue>()
        val paint =
            resolvePaintServer(
                doc = doc,
                refId = refId,
                bounds = bounds,
                alpha = alpha,
                currentColor = TestColors.BLACK,
                onIssue = { issues += it },
            )
        return paint to issues
    }

    // ---- linear, units, transform ---------------------------------------------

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

    // ---- href chains -----------------------------------------------------------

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

    // ---- spec edge cases -------------------------------------------------------

    @Test
    fun `zero stops resolve to None`() {
        val d = doc { linearGradient(id = "g") }
        assertEquals(ResolvedPaint.None, resolve(d).first)
    }

    @Test
    fun `one stop resolves to a solid of that stop`() {
        val d = doc { linearGradient(id = "g") { stop(0.5f, TestColors.RED, opacity = 0.5f) } }
        val solid = assertIs<ResolvedPaint.Solid>(resolve(d, alpha = 0.5f).first)
        assertEquals(1f, solid.color.r)
        assertEquals(0.25f, solid.color.a, absoluteTolerance = 1e-6f, message = "stopOpacity × alpha")
    }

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

    // ---- lenient corners -------------------------------------------------------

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

    // ---- pipeline integration --------------------------------------------------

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
        val root = assertIs<Container>(d.renderTree().single())
        val leaf = assertIs<PathLike>(root.children.single())
        assertIs<ResolvedPaint.Linear>(leaf.fill)
    }
}
