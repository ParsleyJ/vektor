package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.core.projection.internal.domain.ReferenceResolution
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail
import com.parsleyj.vektor.build.document

/**
 * Specifies the `sealed interface SvgGradient` abstraction:
 * both gradient leaves implement it, the seven inheritance-bearing
 * fields are reachable polymorphically through it, geometry stays
 * per-type, and the marker is sealed (exhaustive `when`, no `else`).
 */
class SvgGradientTest {
    private val red = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
    private val blue = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)
    private val black = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)

    @Test
    fun `both gradient nodes are SvgGradient`() {
        val linear = Build.linearGradient(id = "lin")
        val radial = Build.radialGradient(id = "rad")
        assertIs<SvgGradient>(value = linear)
        assertIs<SvgGradient>(value = radial)
    }

    @Test
    fun `SvgGradient is an SvgNode subtype`() {
        val gradient: SvgGradient = Build.linearGradient(id = "lin")
        assertIs<SvgNode>(value = gradient)
    }

    @Test
    fun `shared fields are reachable through the SvgGradient interface`() {
        val transform = Affine.translate(tx = 5f, ty = 0f)
        val stops = persistentListOf(SvgStop(offset = 0f, stopColor = red), SvgStop(offset = 1f, stopColor = blue))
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
        assertEquals(expected = GradientUnits.USER_SPACE_ON_USE, actual = g.gradientUnits)
        assertEquals(expected = transform, actual = g.gradientTransform)
        assertEquals(expected = SpreadMethod.REFLECT, actual = g.spreadMethod)
        assertEquals(expected = "base", actual = g.href)
        assertEquals(expected = stops, actual = g.stops)
        assertEquals(expected = red, actual = g.color)
        assertEquals(expected = "g", actual = g.id)
    }

    @Test
    fun `exhaustive when over SvgGradient needs no else branch`() {
        val linear: SvgGradient = Build.linearGradient(id = "lin")
        val radial: SvgGradient = Build.radialGradient(id = "rad")
        assertEquals(expected = "linear", actual = discriminate(g = linear))
        assertEquals(expected = "radial", actual = discriminate(g = radial))
    }

    @Test
    fun `geometry stays per-type and is not on the interface`() {
        val linear: SvgGradient =
            Build.linearGradient(id = "lin", x1 = Length(value = 7f, unit = LengthUnit.USER))
        val radial: SvgGradient =
            Build.radialGradient(id = "rad", cx = Length(value = 11f, unit = LengthUnit.USER))

        // Geometry is reachable only after narrowing the sealed marker.
        when (linear) {
            is SvgLinearGradient ->
                assertEquals(
                    expected = Length(value = 7f, unit = LengthUnit.USER),
                    actual = linear.x1,
                )

            is SvgRadialGradient -> fail(message = "built a linear gradient, got radial")
        }
        when (radial) {
            is SvgRadialGradient ->
                assertEquals(
                    expected = Length(value = 11f, unit = LengthUnit.USER),
                    actual = radial.cx,
                )

            is SvgLinearGradient -> fail(message = "built a radial gradient, got linear")
        }
    }

    @Test
    fun `mergeChain reads shared fields through the interface cross-type href`() {
        // Regression guard for the GREEN mergeChain rewrite: a radial
        // gradient inherits units, spread, transform, and stops from a
        // linear base across the href edge. A wrong interface read in
        // GREEN would drop one of these.
        val transform = Affine.translate(tx = 5f, ty = 0f)
        val d =
            doc {
                linearGradient(
                    id = "base",
                    gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                    gradientTransform = transform,
                    spreadMethod = SpreadMethod.REFLECT,
                ) {
                    stop(offset = 0f, color = red)
                    stop(offset = 1f, color = blue)
                }
                radialGradient(id = "g", href = "base")
            }
        val g = assertIs<ResolvedPaint.Radial>(value = resolve(doc = d))
        assertEquals(expected = 2, actual = g.stops.size, message = "stops borrowed from the linear base")
        assertEquals(
            expected = SpreadMethod.REFLECT,
            actual = g.spread,
            message = "spreadMethod inherited across types",
        )
        // userSpaceOnUse + the base's translate compose into the shader matrix;
        // the translate(5,0) inherited from the base must be present.
        assertEquals(
            expected = transform,
            actual = g.transform,
            message = "gradientTransform + userSpace units inherited across types",
        )
    }

    /** A 200×100 viewBox doc holding [block]'s nodes, for resolution tests. */
    private fun doc(block: context(ContainerScope) () -> Unit): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) { block() }
        }

    private fun resolve(
        doc: SvgDocument,
        refId: String = "g",
        bounds: Rect = Rect(x = 10f, y = 20f, width = 40f, height = 30f),
        alpha: Float = 1f,
    ): ResolvedPaint {
        val issues = mutableListOf<SvgIssue>()
        val paint =
            PaintProjection.projectPaint(
                paint = Paint.Ref(id = refId),
                currentColor = black,
                alpha = alpha,
                bounds = bounds,
                references = ReferenceResolution(doc = doc, visited = emptySet(), onIssue = { issues += it }),
            )
        assertTrue(actual = issues.isEmpty(), message = "unexpected issues: $issues")
        return paint
    }
}

/** Discriminator used to prove a no-`else` `when` over the sealed marker compiles. */
private fun discriminate(g: SvgGradient): String =
    when (g) {
        is SvgLinearGradient -> "linear"
        is SvgRadialGradient -> "radial"
    }
