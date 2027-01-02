package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `overflow`.
 *
 * `overflow` is **NOT inherited** — the cascade resolves it own-only (the
 * `mixBlendMode`/`isolation` precedent). It is NOT seeded in [Style.INITIAL].
 * The resolved boundary ([ResolvedStyle.overflow]) defaults `null` → [Overflow.HIDDEN]
 * (the SVG UA viewport default — inverted from the CSS initial of `visible`).
 *
 * **Wiring:**
 * - The cascade wires `overflow = own.overflow` (own-only, verified at
 *   `CascadeStyle.kt`) — so the non-inheritance tests and own-value preservation
 *   tests are regression guards.
 * - [ResolvedStyle.overflow] defaults null → [Overflow.HIDDEN] (verified
 *   at `ResolvedStyle.kt`) — the boundary-default test pins that.
 *
 * All tests here are regression guards that confirm the non-inherited contract
 * continues to hold. The end-to-end tests for this issue are in [ExpandUsesTest]
 * (projection) and [OverflowParseTest] (coercer).
 */
class OverflowCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary default: unset overflow → HIDDEN via ResolvedStyle
    // ResolvedStyle.overflow defaults null → HIDDEN.
    // Regression guard — must stay GREEN.
    // =========================================================================

    @Test
    fun `unset overflow resolves to HIDDEN at the boundary`() {
        // ResolvedStyle.overflow returns style.overflow ?: Overflow.HIDDEN.
        val style = Style()
        assertEquals(
            expected = Overflow.HIDDEN,
            actual = ResolvedStyle(style = style).overflow,
            message =
                "ResolvedStyle must default unset overflow to Overflow.HIDDEN (SVG UA viewport default); " +
                    "got ${ResolvedStyle(style = style).overflow}",
        )
    }

    // =========================================================================
    // NOT inherited: parent overflow DOES NOT propagate to a child without own value.
    // The cascade wires `overflow = own.overflow` (own-only).
    // Regression guard — contrast with font-size which DOES inherit.
    // =========================================================================

    @Test
    fun `overflow is NOT inherited so child resolves to null when only parent sets visible`() {
        // Parent <svg> sets overflow=VISIBLE; child <circle> has Style() (no own overflow).
        // After cascade the child's style.overflow must be null (not VISIBLE).
        // This is the key non-inheritance contract: only an element's own authored
        // overflow controls its own viewport-clip gate — never inherited from an ancestor.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(overflow = Overflow.VISIBLE)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = out.root.children.single() as SvgCircle
        assertNull(
            actual = child.style.overflow,
            message =
                "overflow must NOT inherit: child.style.overflow must be null " +
                    "(parent has VISIBLE); got ${child.style.overflow}",
        )
    }

    // =========================================================================
    // Own value is preserved through cascade.
    // Own-only wiring keeps the child's own value.
    // =========================================================================

    @Test
    fun `own overflow is preserved through cascade`() {
        // Child sets its own overflow=VISIBLE; parent has nothing (unset).
        // The child's own VISIBLE must survive the cascade unchanged.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style()) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(overflow = Overflow.VISIBLE))
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = out.root.children.single() as SvgCircle
        assertEquals(
            expected = Overflow.VISIBLE,
            actual = child.style.overflow,
            message = "child's own overflow=VISIBLE must survive cascade; got ${child.style.overflow}",
        )
    }
}
