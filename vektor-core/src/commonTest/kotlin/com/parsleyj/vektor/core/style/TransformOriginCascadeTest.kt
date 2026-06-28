package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgCircle
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Cascade tests for `transform-origin` (STR-5 #182).
 *
 * `transform-origin` is NOT inherited — a parent's value must NOT propagate
 * to children through the cascade. These tests verify the cascade contract
 * only (no projection involved). Both tests pass through [InheritingCascadeStyle]
 * to confirm the "own value only" semantics, mirroring [DisplayNoneCascadeTest].
 *
 * Both tests are RED when run against the current scaffolding because the
 * cascade row (`transformOrigin = own.transformOrigin`) already forwards
 * own-only — however the parser stub returns `null` for every raw value, so
 * the only way to set `transformOrigin` on a node is via the in-memory
 * [Style] constructor. The non-inherited test exercises the correct cascade
 * rule (parent's field must NOT reach child) so it is GREEN at scaffold;
 * the `unset resolves to null` test is also GREEN at scaffold because the
 * initial value is null by design.
 *
 * The tests are therefore **regression-safety locks**: they will stay GREEN
 * through GREEN-phase implementation and alert immediately if someone
 * accidentally marks `transformOrigin` as an inherited property.
 */
class TransformOriginCascadeTest {
    private val cascade = InheritingCascadeStyle()

    /** A non-null [TransformOrigin] to use as the parent's own value. */
    private val parentOrigin =
        TransformOrigin(
            x = OriginComponent.Percent(0.5f),
            y = OriginComponent.Percent(0.5f),
        )

    @Test
    fun `transform-origin is not inherited so child gets its own only`() {
        // Parent has an explicit transform-origin; child has none (Style()).
        // After cascade the child's style.transformOrigin must be null (unset),
        // not the parent's Percent(0.5) value.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(transformOrigin = parentOrigin)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgCircle>(out.root.children.single())
        assertNull(
            child.style.transformOrigin,
            "transform-origin must NOT inherit: child.style.transformOrigin must be null " +
                "after cascade, not the parent's value; got ${child.style.transformOrigin}",
        )
    }

    @Test
    fun `unset transform-origin resolves to null initial`() {
        // An element with no transform-origin set in its own style must
        // have transformOrigin == null after cascade (null IS the initial value).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgCircle>(out.root.children.single())
        assertNull(
            child.style.transformOrigin,
            "an element with no transform-origin must have null after cascade " +
                "(null is the concrete initial value = 0 0); got ${child.style.transformOrigin}",
        )
    }
}
