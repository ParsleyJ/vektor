package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `display:none`.
 *
 * `display` is NOT inherited — a parent with `display:none` does not
 * propagate that value to its children through the cascade. The prune
 * fires at the projector (owns the "skip this node" decision), not via
 * inheritance. These tests verify the cascade contract only.
 */
class DisplayNoneCascadeTest {
    private val cascade = InheritingCascadeStyle()

    @Test
    fun `display none is not inherited so a child of a display none parent has unset display`() {
        // A parent with display=None must NOT push that value onto children via cascade.
        // After cascade the child's style.display must be null (unset), not None.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(display = Display.None)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgCircle>(value = out.root.children.single())
        assertNull(
            actual = child.style.display,
            message =
                "display must not inherit: child.style.display must be null after cascade, " +
                    "not None; got ${child.style.display}",
        )
    }

    @Test
    fun `display inline on a child overrides nothing from the parent and stays inline`() {
        // A child that explicitly sets display=Inline keeps Inline.
        // The parent's display does not override the child's own value through cascade.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(display = Display.None)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(display = Display.Inline))
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgCircle>(value = out.root.children.single())
        assertEquals(
            expected = Display.Inline,
            actual = child.style.display,
            message = "child's explicit display=Inline must survive cascade unchanged; got ${child.style.display}",
        )
    }
}
