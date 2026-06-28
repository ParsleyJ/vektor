package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Cascade tests for `unicode-bidi` (TXT-3 #190).
 *
 * `unicode-bidi` is **NOT inherited** — the `baseline-shift`/`mix-blend-mode`
 * own-only precedent. It is NOT seeded in [Style.INITIAL]. Own value only
 * travels through the cascade (`unicodeBidi = own.unicodeBidi`); a `null`
 * [Style.unicodeBidi] means "unset", defaulted to [UnicodeBidi.NORMAL] at
 * the resolved boundary ([ResolvedStyle.unicodeBidi]).
 *
 * **What is GREEN-at-scaffold vs RED:**
 * - The cascade already wires `unicodeBidi = own.unicodeBidi` (own-only).
 * - [ResolvedStyle.unicodeBidi] already defaults `null` → [UnicodeBidi.NORMAL].
 *
 * Therefore all three tests here are GREEN-at-scaffold (regression guards):
 * the structural plumbing is already in place. They confirm the non-inherited
 * contract and serve as regression guards that it remains correct after #190
 * GREEN-phase implementation.
 */
class UnicodeBidiCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary default: unset unicodeBidi → NORMAL via ResolvedStyle.
    // GREEN-AT-SCAFFOLD: ResolvedStyle.unicodeBidi already returns
    //   style.unicodeBidi ?: SvgInitialValues.UNICODE_BIDI (UnicodeBidi.NORMAL).
    // Regression guard.
    // =========================================================================

    @Test
    fun `unset unicode-bidi resolves to NORMAL at the resolved boundary`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle defaults null → UnicodeBidi.NORMAL.
        val style = Style()
        assertEquals(
            UnicodeBidi.NORMAL,
            ResolvedStyle(style).unicodeBidi,
            "ResolvedStyle must default unset unicodeBidi to UnicodeBidi.NORMAL; " +
                "got ${ResolvedStyle(style).unicodeBidi}",
        )
    }

    // =========================================================================
    // NOT inherited: parent's value does NOT propagate to child without own value.
    // GREEN-AT-SCAFFOLD: cascade wires unicodeBidi = own.unicodeBidi (own-only).
    // Regression guard — contrast with direction which DOES inherit.
    // =========================================================================

    @Test
    fun `unicode-bidi is NOT inherited so child resolves to null when only parent sets bidi-override`() {
        // GREEN-AT-SCAFFOLD: own-only wiring already in place.
        // Parent <svg> sets unicodeBidi=BIDI_OVERRIDE; child <text> has Style() (no own value).
        // After cascade the child's style.unicodeBidi must be null (not BIDI_OVERRIDE).
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(unicodeBidi = UnicodeBidi.BIDI_OVERRIDE)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = out.root.children.single() as SvgText
        assertNull(
            child.style.unicodeBidi,
            "unicode-bidi must NOT inherit: child.style.unicodeBidi must be null " +
                "(parent has BIDI_OVERRIDE); got ${child.style.unicodeBidi}",
        )
    }

    // =========================================================================
    // Own value is preserved through cascade.
    // GREEN-AT-SCAFFOLD: own-only wiring means the child's own value is kept.
    // Regression guard.
    // =========================================================================

    @Test
    fun `own unicode-bidi BIDI_OVERRIDE is preserved through cascade`() {
        // GREEN-AT-SCAFFOLD: unicodeBidi = own.unicodeBidi means the child's own value survives.
        // Child sets its own unicodeBidi=BIDI_OVERRIDE; parent has EMBED.
        // The child's own BIDI_OVERRIDE must survive the cascade unchanged.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(unicodeBidi = UnicodeBidi.EMBED)) {
                    text(x = 0f, y = 0f, style = Style(unicodeBidi = UnicodeBidi.BIDI_OVERRIDE)) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = out.root.children.single() as SvgText
        assertEquals(
            UnicodeBidi.BIDI_OVERRIDE,
            child.style.unicodeBidi,
            "child's own unicodeBidi=BIDI_OVERRIDE must survive cascade; " +
                "got ${child.style.unicodeBidi}",
        )
    }
}
