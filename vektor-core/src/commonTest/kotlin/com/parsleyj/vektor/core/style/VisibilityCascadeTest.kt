package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `visibility`.
 *
 * `visibility` IS inherited — unlike `display`, a parent's
 * `visibility:hidden` propagates to children through the cascade.
 * A descendant can override it back to `Visible`. These tests verify
 * the cascade contract only.
 */
class VisibilityCascadeTest {
    private val cascade = InheritingCascadeStyle()

    @Test
    fun `visibility is inherited so a child of a hidden parent resolves to hidden`() {
        // A parent with visibility=Hidden MUST push that value onto children via cascade.
        // After cascade the child's style.visibility must be Hidden, not null.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(visibility = Visibility.Hidden)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgCircle>(value = out.root.children.single())
        assertEquals(
            expected = Visibility.Hidden,
            actual = child.style.visibility,
            message =
                "visibility must inherit: child.style.visibility must be Hidden after cascade " +
                    "(parent was Hidden, child had no own value); got ${child.style.visibility}",
        )
    }

    @Test
    fun `a visible child overrides a hidden ancestor`() {
        // A child that explicitly sets visibility=Visible wins over a Hidden parent.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(visibility = Visibility.Hidden)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(visibility = Visibility.Visible))
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgCircle>(value = out.root.children.single())
        assertEquals(
            expected = Visibility.Visible,
            actual = child.style.visibility,
            message =
                "child's explicit visibility=Visible must survive cascade unchanged " +
                    "(overrides hidden parent); got ${child.style.visibility}",
        )
    }
}
