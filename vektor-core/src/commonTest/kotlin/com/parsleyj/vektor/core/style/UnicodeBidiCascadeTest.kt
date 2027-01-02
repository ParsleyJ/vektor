package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.UnicodeBidi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `unicode-bidi`.
 *
 * `unicode-bidi` is **NOT inherited** — the `baseline-shift`/`mix-blend-mode`
 * own-only precedent. It is NOT seeded in [Style.INITIAL]. Own value only
 * travels through the cascade (`unicodeBidi = own.unicodeBidi`); a `null`
 * [Style.unicodeBidi] means "unset", defaulted to [UnicodeBidi.NORMAL] at
 * the resolved boundary ([ResolvedStyle.unicodeBidi]).
 *
 * **Wiring:**
 * - The cascade wires `unicodeBidi = own.unicodeBidi` (own-only).
 * - [ResolvedStyle.unicodeBidi] defaults `null` → [UnicodeBidi.NORMAL].
 *
 * All three tests here confirm the non-inherited contract and serve as
 * regression guards that it remains correct.
 */
class UnicodeBidiCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary default: unset unicodeBidi → NORMAL via ResolvedStyle.
    // ResolvedStyle.unicodeBidi returns
    //   style.unicodeBidi ?: SvgInitialValues.UNICODE_BIDI (UnicodeBidi.NORMAL).
    // Regression guard.
    // =========================================================================

    @Test
    fun `unset unicode-bidi resolves to NORMAL at the resolved boundary`() {
        // ResolvedStyle defaults null → UnicodeBidi.NORMAL.
        val style = Style()
        assertEquals(
            expected = UnicodeBidi.NORMAL,
            actual = ResolvedStyle(style = style).unicodeBidi,
            message =
                "ResolvedStyle must default unset unicodeBidi to UnicodeBidi.NORMAL; " +
                    "got ${ResolvedStyle(style = style).unicodeBidi}",
        )
    }

    // =========================================================================
    // NOT inherited: parent's value does NOT propagate to child without own value.
    // The cascade wires unicodeBidi = own.unicodeBidi (own-only).
    // Regression guard — contrast with direction which DOES inherit.
    // =========================================================================

    @Test
    fun `unicode-bidi is NOT inherited so child resolves to null when only parent sets bidi-override`() {
        // Own-only wiring.
        // Parent <svg> sets unicodeBidi=BIDI_OVERRIDE; child <text> has Style() (no own value).
        // After cascade the child's style.unicodeBidi must be null (not BIDI_OVERRIDE).
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(unicodeBidi = UnicodeBidi.BIDI_OVERRIDE)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = out.root.children.single() as SvgText
        assertNull(
            actual = child.style.unicodeBidi,
            message =
                "unicode-bidi must NOT inherit: child.style.unicodeBidi must be null " +
                    "(parent has BIDI_OVERRIDE); got ${child.style.unicodeBidi}",
        )
    }

    // =========================================================================
    // Own value is preserved through cascade.
    // Own-only wiring means the child's own value is kept.
    // Regression guard.
    // =========================================================================

    @Test
    fun `own unicode-bidi BIDI_OVERRIDE is preserved through cascade`() {
        // unicodeBidi = own.unicodeBidi means the child's own value survives.
        // Child sets its own unicodeBidi=BIDI_OVERRIDE; parent has EMBED.
        // The child's own BIDI_OVERRIDE must survive the cascade unchanged.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(unicodeBidi = UnicodeBidi.EMBED)) {
                    text(x = 0f, y = 0f, style = Style(unicodeBidi = UnicodeBidi.BIDI_OVERRIDE)) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = out.root.children.single() as SvgText
        assertEquals(
            expected = UnicodeBidi.BIDI_OVERRIDE,
            actual = child.style.unicodeBidi,
            message =
                "child's own unicodeBidi=BIDI_OVERRIDE must survive cascade; " +
                    "got ${child.style.unicodeBidi}",
        )
    }
}
