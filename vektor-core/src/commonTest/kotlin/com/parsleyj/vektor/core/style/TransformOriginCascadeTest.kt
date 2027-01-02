package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TransformOrigin
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `transform-origin`.
 *
 * `transform-origin` is NOT inherited — a parent's value must NOT propagate
 * to children through the cascade. These tests verify the cascade contract
 * only (no projection involved). Both tests pass through [InheritingCascadeStyle]
 * to confirm the "own value only" semantics, mirroring [DisplayNoneCascadeTest].
 *
 * The cascade row (`transformOrigin = own.transformOrigin`) forwards own-only.
 * The non-inherited test sets the parent's `transformOrigin` via the in-memory
 * [Style] constructor and exercises the correct cascade rule (parent's field
 * must NOT reach child); the `unset resolves to null` test pins that the
 * initial value is null by design.
 *
 * The tests are therefore **regression-safety locks**: they alert immediately
 * if someone accidentally marks `transformOrigin` as an inherited property.
 */
class TransformOriginCascadeTest {
    private val cascade = InheritingCascadeStyle()

    /** A non-null [TransformOrigin] to use as the parent's own value. */
    private val parentOrigin =
        TransformOrigin(
            x = OriginComponent.Percent(fraction = 0.5f),
            y = OriginComponent.Percent(fraction = 0.5f),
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
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgCircle>(value = out.root.children.single())
        assertNull(
            actual = child.style.transformOrigin,
            message =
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
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgCircle>(value = out.root.children.single())
        assertNull(
            actual = child.style.transformOrigin,
            message =
                "an element with no transform-origin must have null after cascade " +
                    "(null is the concrete initial value = 0 0); got ${child.style.transformOrigin}",
        )
    }
}
