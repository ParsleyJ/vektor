package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.PaintProjection
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Specifies the `sealed interface SvgGradient` abstraction (issue #19):
 * both gradient leaves implement it, the seven inheritance-bearing
 * fields are reachable polymorphically through it, geometry stays
 * per-type, and the marker is sealed (exhaustive `when`, no `else`).
 *
 * RED-phase note: these tests are written against the [SvgGradient]
 * scaffolding. On a tree WITHOUT that interface declared they fail to
 * compile (no `SvgGradient` type; shared fields not exposed on a common
 * supertype) — a valid RED. Against the in-place scaffolding tests 1–5
 * compile and PASS (they pin the intended shape the scaffold already
 * satisfies). Test 6 is a behaviour-preserving regression guard for the
 * GREEN `mergeChain` rewrite: it passes now and must keep passing after
 * the duplicated shared-field reads collapse to one interface read.
 */
class SvgGradientTest {
    private val red = Color.Resolved(1f, 0f, 0f, 1f)
    private val blue = Color.Resolved(0f, 0f, 1f, 1f)
    private val black = Color.Resolved(0f, 0f, 0f, 1f)

    /** A 200×100 viewBox doc holding [block]'s nodes, for resolution tests. */
    private fun doc(block: context(ContainerScope) () -> Unit): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 200f, 100f)) { block() }
        }

    private fun resolve(
        doc: SvgDocument,
        refId: String = "g",
        bounds: Rect = Rect(10f, 20f, 40f, 30f),
        alpha: Float = 1f,
    ): ResolvedPaint {
        val issues = mutableListOf<SvgIssue>()
        val paint =
            PaintProjection.resolvePaint(
                paint = Paint.Ref(refId),
                currentColor = black,
                alpha = alpha,
                doc = doc,
                bounds = bounds,
                onIssue = { issues += it },
                visited = emptySet(),
            )
        assertTrue(issues.isEmpty(), "unexpected issues: $issues")
        return paint
    }

    @Test
    fun `both gradient nodes are SvgGradient`() {
        val linear = Build.linearGradient(id = "lin")
        val radial = Build.radialGradient(id = "rad")
        assertIs<SvgGradient>(linear)
        assertIs<SvgGradient>(radial)
    }

    @Test
    fun `SvgGradient is an SvgNode subtype`() {
        val gradient: SvgGradient = Build.linearGradient(id = "lin")
        assertIs<SvgNode>(gradient)
    }

    @Test
    fun `shared fields are reachable through the SvgGradient interface`() {
        val transform = Affine.translate(5f, 0f)
        val stops = persistentListOf(SvgStop(0f, red), SvgStop(1f, blue))
        val g: SvgGradient =
            Build.linearGradient(
                id = "g",
                gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                gradientTransform = transform,
                spreadMethod = SpreadMethod.REFLECT,
                href = "base",
                stops = stops,
                color = red,
            )
        // Read every shared accessor through the interface — no narrowing.
        assertEquals(GradientUnits.USER_SPACE_ON_USE, g.gradientUnits)
        assertEquals(transform, g.gradientTransform)
        assertEquals(SpreadMethod.REFLECT, g.spreadMethod)
        assertEquals("base", g.href)
        assertEquals(stops, g.stops)
        assertEquals(red, g.color)
        assertEquals("g", g.id)
    }

    @Test
    fun `exhaustive when over SvgGradient needs no else branch`() {
        val linear: SvgGradient = Build.linearGradient(id = "lin")
        val radial: SvgGradient = Build.radialGradient(id = "rad")
        assertEquals("linear", discriminate(linear))
        assertEquals("radial", discriminate(radial))
    }

    @Test
    fun `geometry stays per-type and is not on the interface`() {
        val linear: SvgGradient =
            Build.linearGradient(id = "lin", x1 = Length(7f, LengthUnit.USER))
        val radial: SvgGradient =
            Build.radialGradient(id = "rad", cx = Length(11f, LengthUnit.USER))

        // Geometry is reachable only after narrowing the sealed marker.
        when (linear) {
            is SvgLinearGradient -> assertEquals(Length(7f, LengthUnit.USER), linear.x1)
            is SvgRadialGradient -> fail("built a linear gradient, got radial")
        }
        when (radial) {
            is SvgRadialGradient -> assertEquals(Length(11f, LengthUnit.USER), radial.cx)
            is SvgLinearGradient -> fail("built a radial gradient, got linear")
        }
    }

    @Test
    fun `mergeChain reads shared fields through the interface cross-type href`() {
        // Regression guard for the GREEN mergeChain rewrite: a radial
        // gradient inherits units, spread, transform, and stops from a
        // linear base across the href edge. A wrong interface read in
        // GREEN would drop one of these.
        val transform = Affine.translate(5f, 0f)
        val d =
            doc {
                linearGradient(
                    id = "base",
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                    gradientTransform = transform,
                    spreadMethod = SpreadMethod.REFLECT,
                ) {
                    stop(0f, red)
                    stop(1f, blue)
                }
                radialGradient(id = "g", href = "base")
            }
        val g = assertIs<ResolvedPaint.Radial>(resolve(d))
        assertEquals(2, g.stops.size, "stops borrowed from the linear base")
        assertEquals(SpreadMethod.REFLECT, g.spread, "spreadMethod inherited across types")
        // userSpaceOnUse + the base's translate compose into the shader matrix;
        // the translate(5,0) inherited from the base must be present.
        assertEquals(transform, g.transform, "gradientTransform + userSpace units inherited across types")
    }
}

/** Discriminator used to prove a no-`else` `when` over the sealed marker compiles. */
private fun discriminate(g: SvgGradient): String =
    when (g) {
        is SvgLinearGradient -> "linear"
        is SvgRadialGradient -> "radial"
    }
