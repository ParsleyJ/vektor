package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `mix-blend-mode` and `isolation`.
 *
 * Both properties are **NOT inherited** — the cascade resolves them
 * own-only (the `transform-origin`/`baseline-shift` precedent). Neither
 * is seeded in [Style.INITIAL]. The resolved boundary
 * ([ResolvedStyle.mixBlendMode] / [ResolvedStyle.isolation]) defaults
 * `null` → [BlendMode.Normal] / [Isolation.AUTO] respectively.
 *
 * **Wiring:**
 * - The cascade wires `mixBlendMode = own.mixBlendMode` and
 *   `isolation = own.isolation` (own-only) — so all three non-inheritance
 *   pattern tests here are regression guards.
 * - [ResolvedStyle] defaults both; the boundary-default tests pin that.
 *
 * All tests are regression guards that confirm the non-inherited contract
 * continues to hold.
 */
class MixBlendModeCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaults: unset → initial value via ResolvedStyle
    // Both defaulting lines are wired.
    // Regression guards — must stay GREEN.
    // =========================================================================

    @Test
    fun `unset mix-blend-mode resolves to Normal at the resolved boundary`() {
        // ResolvedStyle.mixBlendMode defaults null → BlendMode.Normal.
        val style = Style()
        assertEquals(
            expected = BlendMode.Normal,
            actual = ResolvedStyle(style = style).mixBlendMode,
            message =
                "ResolvedStyle must default unset mixBlendMode to BlendMode.Normal; " +
                    "got ${ResolvedStyle(style = style).mixBlendMode}",
        )
    }

    @Test
    fun `unset isolation resolves to AUTO at the resolved boundary`() {
        // ResolvedStyle.isolation defaults null → Isolation.AUTO.
        val style = Style()
        assertEquals(
            expected = Isolation.AUTO,
            actual = ResolvedStyle(style = style).isolation,
            message =
                "ResolvedStyle must default unset isolation to Isolation.AUTO; " +
                    "got ${ResolvedStyle(style = style).isolation}",
        )
    }

    // =========================================================================
    // NOT inherited: parent's value does NOT propagate to a child without
    // its own value. The child's style field stays null after cascade.
    // Own-only wiring.
    // Regression guards — contrast with font-size which DOES inherit.
    // =========================================================================

    @Test
    fun `mix-blend-mode is NOT inherited so child resolves to null when only parent sets it`() {
        // Parent <svg> sets mixBlendMode=Multiply; child <circle> has Style() (no own value).
        // After cascade the child's style.mixBlendMode must be null (not Multiply).
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(mixBlendMode = BlendMode.Multiply)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = out.root.children.single() as SvgCircle
        assertNull(
            actual = child.style.mixBlendMode,
            message =
                "mix-blend-mode must NOT inherit: child.style.mixBlendMode must be null " +
                    "(parent has Multiply); got ${child.style.mixBlendMode}",
        )
    }

    @Test
    fun `isolation is NOT inherited so child resolves to null when only parent sets it`() {
        // Parent <svg> sets isolation=ISOLATE; child <circle> has Style() (no own value).
        // After cascade the child's style.isolation must be null (not ISOLATE).
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(isolation = Isolation.ISOLATE)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = out.root.children.single() as SvgCircle
        assertNull(
            actual = child.style.isolation,
            message =
                "isolation must NOT inherit: child.style.isolation must be null " +
                    "(parent has ISOLATE); got ${child.style.isolation}",
        )
    }

    // =========================================================================
    // Own value is preserved through cascade.
    // Own-only wiring means the child's own value is kept.
    // =========================================================================

    @Test
    fun `own mix-blend-mode is preserved through cascade`() {
        // Child sets its own mixBlendMode=Screen; parent has Multiply.
        // The child's own Screen must survive the cascade unchanged.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(mixBlendMode = BlendMode.Multiply)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(mixBlendMode = BlendMode.Screen))
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = out.root.children.single() as SvgCircle
        assertEquals(
            expected = BlendMode.Screen,
            actual = child.style.mixBlendMode,
            message = "child's own mixBlendMode=Screen must survive cascade; got ${child.style.mixBlendMode}",
        )
    }

    @Test
    fun `own isolation is preserved through cascade`() {
        // Child sets its own isolation=ISOLATE; parent has AUTO.
        // The child's own ISOLATE must survive the cascade unchanged.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(isolation = Isolation.AUTO)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(isolation = Isolation.ISOLATE))
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = out.root.children.single() as SvgCircle
        assertEquals(
            expected = Isolation.ISOLATE,
            actual = child.style.isolation,
            message = "child's own isolation=ISOLATE must survive cascade; got ${child.style.isolation}",
        )
    }
}
