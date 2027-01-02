package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.core.projection.internal.domain.TextFlattening
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Cascade and text-flattening tests for `baseline-shift`.
 *
 * **Design notes — non-inheritance:**
 * `baseline-shift` is NOT inherited. Unlike `letter-spacing` (which seeds
 * `INITIAL = 0f` and threads the value downward), `baseline-shift` uses
 * the `textDecoration` pattern: NOT seeded in [Style.INITIAL], own-value
 * only in cascade, null → [BaselineShift.Baseline] at the resolved
 * boundary ([ResolvedStyle.baselineShift]).
 *
 * **Design notes — accumulation:**
 * The core new behavior is ACCUMULATION in [TextFlattening.flatten]:
 * nested tspans each CONTRIBUTE their shift (sum, not replace), and
 * `baseline` contributes 0 (it does NOT reset an existing accumulation).
 * `sub`/`super`/`<percentage>` resolve against the declaring element's
 * resolved `fontSize` at flatten time. `<length>` is direct user units.
 */
class BaselineShiftCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset baselineShift → Baseline via ResolvedStyle
    // ResolvedStyle.baselineShift returns
    //   style.baselineShift ?: SvgInitialValues.BASELINE_SHIFT (Baseline).
    // Regression guard — must stay GREEN.
    // =========================================================================

    @Test
    fun `unset baseline-shift resolves to Baseline at the resolved boundary`() {
        // ResolvedStyle defaults null → Baseline.
        val style = Style()
        assertIs<BaselineShift.Baseline>(
            value = ResolvedStyle(style = style).baselineShift,
            message =
                "ResolvedStyle must default unset baselineShift to Baseline; " +
                    "got ${ResolvedStyle(style = style).baselineShift}",
        )
    }

    // =========================================================================
    // NOT inherited: parent baseline-shift does NOT propagate to child.
    // The cascade wires baselineShift = own.baselineShift (own only).
    // Regression guard — contrast with letter-spacing which DOES inherit.
    // =========================================================================

    @Test
    fun `baseline-shift on parent svg does NOT propagate to child text element`() {
        // If this were inherited, child.style.baselineShift would equal Super;
        // since it is NOT inherited, child.style.baselineShift must remain null.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(baselineShift = BaselineShift.Super)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertNull(
            actual = child.style.baselineShift,
            message =
                "baseline-shift must NOT inherit; child.style.baselineShift must be null " +
                    "(parent has Super); got ${child.style.baselineShift}",
        )
    }

    @Test
    fun `baseline-shift on parent text element does NOT propagate to inner tspan via cascade`() {
        // The cascade only touches SvgText (not tspan children —
        // tspan style layering happens in TextFlattening, not the cascade).
        // Tspan style is a per-run Style object, not a cascaded node.
        // We drive through TextFlattening directly to verify foldRunStyle does NOT
        // treat baselineShift as an inherited field.
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(), // no own baselineShift on the tspan
                    runs = persistentListOf(SvgTextRun.Text(content = "child")),
                ),
            )
        // Parent text has Super on it; the tspan has none.
        val parentStyle = Style(baselineShift = BaselineShift.Super)
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = parentStyle,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size, message = "one tspan run must flatten to one resolved run")
        // The tspan's own baselineShift is absent; if it were inherited the
        // resolved run.baselineShift would be non-zero (positive from Super).
        // Since accumulation starts at 0 and this tspan contributes nothing,
        // the accumulated baselineShift for the child run must stay 0f.
        assertEquals(
            expected = 0f,
            actual = out.single().baselineShift,
            message =
                "baseline-shift must NOT be inherited by a tspan without its own value; " +
                    "expected 0f, got ${out.single().baselineShift}",
        )
    }

    // =========================================================================
    // Own value is carried through when set.
    // Cascade own-only wire.
    // =========================================================================

    @Test
    fun `text element with own baseline-shift retains it after cascade`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style(baselineShift = BaselineShift.Sub)) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertIs<BaselineShift.Sub>(
            value = child.style.baselineShift,
            message = "text's own baselineShift=Sub must survive cascade; got ${child.style.baselineShift}",
        )
    }

    // =========================================================================
    // TextFlattening accumulation — the core new behavior.
    // =========================================================================

    @Test
    fun `single tspan with Length 10 yields run baselineShift of 10f`() {
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(baselineShift = BaselineShift.Length(userUnits = 10f)),
                    runs = persistentListOf(SvgTextRun.Text(content = "raised")),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size, message = "one tspan run must flatten to one resolved run")
        assertEquals(
            expected = 10f,
            actual = out.single().baselineShift,
            message =
                "tspan baseline-shift=Length(10f) must yield run.baselineShift=10f; " +
                    "got ${out.single().baselineShift}",
        )
    }

    @Test
    fun `single tspan with Percentage 50 pct and fontSize F yields run baselineShift of 0 point 5 times F`() {
        // Percentage resolves against the declaring tspan's font-size at flatten time.
        // Here fontSize = 20f so 50% → 0.5 × 20f = 10f.
        val fontSize = 20f
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(baselineShift = BaselineShift.Percentage(fraction = 0.5f), fontSize = fontSize),
                    runs = persistentListOf(SvgTextRun.Text(content = "raised")),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size, message = "one tspan run must flatten to one resolved run")
        assertEquals(
            expected = 0.5f * fontSize,
            actual = out.single().baselineShift,
            absoluteTolerance = 0.01f,
            message =
                "tspan baseline-shift=50% at fontSize=20f must yield run.baselineShift≈10f; " +
                    "got ${out.single().baselineShift}",
        )
    }

    @Test
    fun `nested tspans with Length 10 and Length 5 yield cumulative baselineShift of 15f`() {
        // Outer tspan shifts 10f up; inner tspan shifts 5f more up.
        // Total cumulative shift on the inner run = 10 + 5 = 15f.
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(baselineShift = BaselineShift.Length(userUnits = 10f)),
                    runs =
                        persistentListOf(
                            SvgTextRun.Tspan(
                                style = Style(baselineShift = BaselineShift.Length(userUnits = 5f)),
                                runs = persistentListOf(SvgTextRun.Text(content = "doubly raised")),
                            ),
                        ),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size, message = "nested tspans flatten to one leaf run")
        assertEquals(
            expected = 15f,
            actual = out.single().baselineShift,
            message =
                "nested Length(10)+Length(5) must cumulate to 15f; " +
                    "got ${out.single().baselineShift}",
        )
    }

    @Test
    fun `baseline keyword contributes 0 and does NOT reset accumulated shift`() {
        // Structure: outer 20%, middle Baseline, inner 20% (at fontSize F each).
        // Expected: 0.2F + 0 + 0.2F = 0.4F. Baseline does NOT reset.
        val fontSize = 30f
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(baselineShift = BaselineShift.Percentage(fraction = 0.2f), fontSize = fontSize),
                    runs =
                        persistentListOf(
                            SvgTextRun.Tspan(
                                style = Style(baselineShift = BaselineShift.Baseline, fontSize = fontSize),
                                runs =
                                    persistentListOf(
                                        SvgTextRun.Tspan(
                                            style =
                                                Style(
                                                    baselineShift = BaselineShift.Percentage(fraction = 0.2f),
                                                    fontSize = fontSize,
                                                ),
                                            runs = persistentListOf(SvgTextRun.Text(content = "three levels")),
                                        ),
                                    ),
                            ),
                        ),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL.copy(fontSize = fontSize),
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size, message = "three nested tspans flatten to one leaf run")
        assertEquals(
            expected = 0.4f * fontSize,
            actual = out.single().baselineShift,
            absoluteTolerance = 0.05f,
            message =
                "20%+baseline+20% at fontSize=$fontSize must cumulate to ${0.4f * fontSize}f " +
                    "(baseline does NOT reset); got ${out.single().baselineShift}",
        )
    }

    @Test
    fun `super tspan yields positive baselineShift that is a fraction of the font size`() {
        // We don't pin the exact fraction (the implementation picks the constant);
        // we assert the SIGN and that the shift is a positive fraction of fontSize.
        val fontSize = 24f
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(baselineShift = BaselineShift.Super, fontSize = fontSize),
                    runs = persistentListOf(SvgTextRun.Text(content = "sup")),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size)
        val shift = out.single().baselineShift
        assertTrue(
            actual = shift > 0f,
            message = "Super baseline-shift must produce a positive (upward) shift; got $shift",
        )
        assertTrue(
            actual = shift < fontSize,
            message = "Super baseline-shift must be a sub-font-size fraction of fontSize=$fontSize; got $shift",
        )
    }

    @Test
    fun `sub tspan yields negative baselineShift that is a fraction of the font size`() {
        // We assert the SIGN (negative = downward in upward-positive coordinates).
        val fontSize = 24f
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(baselineShift = BaselineShift.Sub, fontSize = fontSize),
                    runs = persistentListOf(SvgTextRun.Text(content = "sub")),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size)
        val shift = out.single().baselineShift
        assertTrue(
            actual = shift < 0f,
            message = "Sub baseline-shift must produce a negative (downward) shift; got $shift",
        )
        assertTrue(
            actual = shift > -fontSize,
            message = "Sub baseline-shift must be within font-size bounds; got $shift vs -$fontSize",
        )
    }
}
