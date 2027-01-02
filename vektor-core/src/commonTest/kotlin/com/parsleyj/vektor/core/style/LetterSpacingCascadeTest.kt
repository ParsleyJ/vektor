package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.core.projection.internal.domain.TextFlattening
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade and text-flattening tests for `letter-spacing`.
 *
 * **Design notes:**
 *
 * Unlike `textDecoration` (which is NOT seeded in [Style.INITIAL] for CoW
 * reasons), `letterSpacing` IS seeded in INITIAL as `0f` — the [fontSize]
 * precedent. The cascade root therefore always carries a concrete `0f`, so
 * the cascade inheritance wire works the same way as font-size, not
 * text-decoration.
 *
 * Cascade inheritance and [TextFlattening.foldRunStyle] are both wired via
 * `own.letterSpacing ?: inherited.letterSpacing` in the production code, so:
 *
 * - Tests that exercise the cascade inheritance wire serve as regression
 *   guards over that structural plumbing.
 *
 * - Tests that read `ResolvedStyle.letterSpacing` on a **root-unset** node
 *   pin the INITIAL seed: the value is 0f even without a parse.
 *
 * Tests at this layer also exercise the resolved view on an OWN-set node:
 * when `Style.letterSpacing` is populated directly, the cascade and
 * resolved-boundary must pass it through. These confirm that the downstream
 * plumbing reads whatever value the parser delivers.
 *
 * Parser tests drive the actual "letter-spacing parses correctly and the full
 * stack works end-to-end" cases.
 */
class LetterSpacingCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset letterSpacing → 0f
    // INITIAL seeds 0f, so ResolvedStyle always returns 0f for an unset node.
    // This is a regression guard.
    // =========================================================================

    @Test
    fun `unset letter-spacing on text element resolves to 0f when no parent sets it`() {
        // INITIAL seeds letterSpacing = 0f.
        // ResolvedStyle.letterSpacing returns style.letterSpacing ?: 0f.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = 0f,
            actual = ResolvedStyle(style = child.style).letterSpacing,
            message =
                "ResolvedStyle must default unset letterSpacing to 0f; " +
                    "got ${ResolvedStyle(style = child.style).letterSpacing}",
        )
    }

    // =========================================================================
    // Own value wins over inherited.
    // resolveStyle has letterSpacing = own ?: inherited.
    // =========================================================================

    @Test
    fun `text element with own letter-spacing wins over inherited parent value`() {
        // Own value wins via the ?: chain.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(letterSpacing = 3f)) {
                    text(x = 0f, y = 0f, style = Style(letterSpacing = 10f)) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = 10f,
            actual = child.style.letterSpacing,
            message =
                "own letterSpacing=10f must win over parent letterSpacing=3f; " +
                    "got ${child.style.letterSpacing}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's resolved value.
    // Confirms the resolveStyle wire.
    // =========================================================================

    @Test
    fun `unset text child inherits letter-spacing from parent svg element`() {
        // Confirms the letterSpacing = own ?: inherited wire.
        // Uses svg as the parent (mirrors the textDecoration cascade precedent).
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(letterSpacing = 5f)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = 5f,
            actual = child.style.letterSpacing,
            message = "text must inherit letterSpacing=5f from parent svg; got ${child.style.letterSpacing}",
        )
    }

    // =========================================================================
    // ResolvedStyle pass-through for own-set value.
    // A direct Style(letterSpacing=7f) construction exercises the resolved view
    // in isolation. This confirms the downstream chain carries whatever the
    // parser delivers.
    // =========================================================================

    @Test
    fun `ResolvedStyle passes through an explicitly set letter-spacing value`() {
        // Build a style directly so the resolved view is exercised in isolation.
        // If the resolved layer were to ignore or reset the field this would fail.
        val style = Style(letterSpacing = 7f)
        assertEquals(
            expected = 7f,
            actual = ResolvedStyle(style = style).letterSpacing,
            message =
                "ResolvedStyle must return the own letterSpacing=7f unchanged; " +
                    "got ${ResolvedStyle(style = style).letterSpacing}",
        )
    }

    // =========================================================================
    // TextFlattening.foldRunStyle — tspan letter-spacing layering.
    // foldRunStyle has letterSpacing = own ?: parent.
    // =========================================================================

    @Test
    fun `tspan with letter-spacing inside text propagates the tspan value to the run`() {
        // Confirms the foldRunStyle wire.
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(letterSpacing = 10f),
                    runs = persistentListOf(SvgTextRun.Text(content = "spaced")),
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
            actual = out.single().style.letterSpacing,
            message =
                "tspan letterSpacing=10f must fold into the run's ResolvedTextStyle; " +
                    "got ${out.single().style.letterSpacing}",
        )
    }

    @Test
    fun `tspan with no letter-spacing inherits the parent text element value`() {
        // Confirms the foldRunStyle inheritance wire.
        val parentStyle = Style(letterSpacing = 3f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(),
                    runs = persistentListOf(SvgTextRun.Text(content = "inherited")),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = parentStyle,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size)
        assertEquals(
            expected = 3f,
            actual = out.single().style.letterSpacing,
            message =
                "unset tspan must inherit parent's letterSpacing=3f via foldRunStyle; " +
                    "got ${out.single().style.letterSpacing}",
        )
    }

    @Test
    fun `tspan explicit letter-spacing overrides the parent text element value`() {
        // Own wins.
        val parentStyle = Style(letterSpacing = 3f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(letterSpacing = 10f),
                    runs = persistentListOf(SvgTextRun.Text(content = "override")),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = parentStyle,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size)
        assertEquals(
            expected = 10f,
            actual = out.single().style.letterSpacing,
            message =
                "tspan own letterSpacing=10f must win over parent=3f via foldRunStyle; " +
                    "got ${out.single().style.letterSpacing}",
        )
    }

    @Test
    fun `unset run in unset text resolves to 0f on the run via INITIAL seeding`() {
        // INITIAL seeds letterSpacing=0f; foldRunStyle propagates it.
        val runs = persistentListOf(SvgTextRun.Text(content = "plain"))
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 1, actual = out.size)
        assertEquals(
            expected = 0f,
            actual = out.single().style.letterSpacing,
            message =
                "a run with no spacing anywhere must carry 0f (from INITIAL seed); " +
                    "got ${out.single().style.letterSpacing}",
        )
    }

    @Test
    fun `mixed-spacing tspan with own spacing and sibling tspan without it`() {
        // A two-tspan text: first tspan has letterSpacing=10, second has none.
        // First run sees 10f (own); second run inherits 3f from the parent text.
        val parentStyle = Style(letterSpacing = 3f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(letterSpacing = 10f),
                    runs = persistentListOf(SvgTextRun.Text(content = "wide")),
                ),
                SvgTextRun.Tspan(
                    style = Style(),
                    runs = persistentListOf(SvgTextRun.Text(content = "normal")),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = parentStyle,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(expected = 2, actual = out.size, message = "two tspan runs must flatten to two resolved runs")
        assertEquals(
            expected = 10f,
            actual = out[0].style.letterSpacing,
            message = "first tspan own letterSpacing=10f; got ${out[0].style.letterSpacing}",
        )
        assertEquals(
            expected = 3f,
            actual = out[1].style.letterSpacing,
            message = "second tspan inherits parent letterSpacing=3f; got ${out[1].style.letterSpacing}",
        )
    }
}
