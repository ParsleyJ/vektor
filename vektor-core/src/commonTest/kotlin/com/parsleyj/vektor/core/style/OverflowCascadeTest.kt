package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgCircle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Cascade tests for `overflow` (PAI-8 #183).
 *
 * `overflow` is **NOT inherited** — the cascade resolves it own-only (the
 * `mixBlendMode`/`isolation` precedent). It is NOT seeded in [Style.INITIAL].
 * The resolved boundary ([ResolvedStyle.overflow]) defaults `null` → [Overflow.HIDDEN]
 * (the SVG UA viewport default — inverted from the CSS initial of `visible`).
 *
 * **What is GREEN-at-scaffold vs RED:**
 * - The cascade already wires `overflow = own.overflow` (own-only, verified at
 *   `CascadeStyle.kt:393`) — so the non-inheritance tests and own-value preservation
 *   tests are GREEN-at-scaffold (regression guards).
 * - [ResolvedStyle.overflow] already defaults null → [Overflow.HIDDEN] (verified
 *   at `ResolvedStyle.kt:108`) — so the boundary-default test is also GREEN-at-scaffold.
 *
 * All tests here are regression guards that confirm the non-inherited contract is
 * already wired and continues to hold through implementation. The genuine RED
 * tests for this issue are in [ExpandUsesTest] (projection) and [OverflowParseTest]
 * (coercer).
 */
class OverflowCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary default: unset overflow → HIDDEN via ResolvedStyle
    // GREEN-AT-SCAFFOLD: ResolvedStyle.overflow is already defaulting null → HIDDEN.
    // Regression guard — must stay GREEN.
    // =========================================================================

    @Test
    fun `unset overflow resolves to HIDDEN at the boundary`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle.overflow returns style.overflow ?: Overflow.HIDDEN.
        val style = Style()
        assertEquals(
            Overflow.HIDDEN,
            ResolvedStyle(style).overflow,
            "ResolvedStyle must default unset overflow to Overflow.HIDDEN (SVG UA viewport default); " +
                "got ${ResolvedStyle(style).overflow}",
        )
    }

    // =========================================================================
    // NOT inherited: parent overflow DOES NOT propagate to a child without own value.
    // GREEN-AT-SCAFFOLD: cascade wires `overflow = own.overflow` (own-only).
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
        val out = cascade(doc, NoopIssueSink)
        val child = out.root.children.single() as SvgCircle
        assertNull(
            child.style.overflow,
            "overflow must NOT inherit: child.style.overflow must be null " +
                "(parent has VISIBLE); got ${child.style.overflow}",
        )
    }

    // =========================================================================
    // Own value is preserved through cascade.
    // GREEN-AT-SCAFFOLD: own-only wiring keeps the child's own value.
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
        val out = cascade(doc, NoopIssueSink)
        val child = out.root.children.single() as SvgCircle
        assertEquals(
            Overflow.VISIBLE,
            child.style.overflow,
            "child's own overflow=VISIBLE must survive cascade; got ${child.style.overflow}",
        )
    }
}
