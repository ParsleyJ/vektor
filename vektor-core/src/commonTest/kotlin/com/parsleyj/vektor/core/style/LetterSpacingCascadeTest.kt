package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.projection.internal.TextFlattening
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Cascade and text-flattening tests for `letter-spacing` (TXT-2).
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
 * `own.letterSpacing ?: inherited.letterSpacing` in the production code.
 * Those wiring paths **already exist** in the scaffold, so:
 *
 * - Tests that exercise the cascade inheritance wire are **GREEN-at-scaffold**
 *   (labeled below): the structural plumbing is in place. They serve as
 *   regression guards.
 *
 * - Tests that read `ResolvedStyle.letterSpacing` on a **root-unset** node
 *   are also GREEN-at-scaffold (INITIAL seeds 0f, so the value is 0f even
 *   without a parse).
 *
 * The RED tests at this layer exercise the resolved view on an OWN-set node:
 * when `Style.letterSpacing` is populated directly (bypassing the parser stub),
 * the cascade and resolved-boundary must pass it through. These confirm that
 * the downstream plumbing reads whatever value the parser eventually delivers.
 *
 * Parser tests (RED there because the stub returns null) drive the actual
 * "letter-spacing parses correctly and the full stack works end-to-end" cases.
 */
class LetterSpacingCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset letterSpacing → 0f
    // GREEN-AT-SCAFFOLD: INITIAL seeds 0f, so ResolvedStyle always returns 0f
    // for an unset node. This is a regression guard.
    // =========================================================================

    @Test
    fun `unset letter-spacing on text element resolves to 0f when no parent sets it`() {
        // GREEN-AT-SCAFFOLD: INITIAL seeds letterSpacing = 0f.
        // ResolvedStyle.letterSpacing returns style.letterSpacing ?: 0f.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            0f,
            ResolvedStyle(child.style).letterSpacing,
            "ResolvedStyle must default unset letterSpacing to 0f; " +
                "got ${ResolvedStyle(child.style).letterSpacing}",
        )
    }

    // =========================================================================
    // Own value wins over inherited.
    // GREEN-AT-SCAFFOLD: resolveStyle already has letterSpacing = own ?: inherited.
    // =========================================================================

    @Test
    fun `text element with own letter-spacing wins over inherited parent value`() {
        // GREEN-AT-SCAFFOLD: own value wins via the ?: chain.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(letterSpacing = 3f)) {
                    text(x = 0f, y = 0f, style = Style(letterSpacing = 10f)) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            10f,
            child.style.letterSpacing,
            "own letterSpacing=10f must win over parent letterSpacing=3f; " +
                "got ${child.style.letterSpacing}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's resolved value.
    // GREEN-AT-SCAFFOLD: resolveStyle wire confirmed.
    // =========================================================================

    @Test
    fun `unset text child inherits letter-spacing from parent svg element`() {
        // GREEN-AT-SCAFFOLD: letterSpacing = own ?: inherited wire confirmed.
        // Uses svg as the parent (mirrors the textDecoration cascade precedent).
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(letterSpacing = 5f)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            5f,
            child.style.letterSpacing,
            "text must inherit letterSpacing=5f from parent svg; got ${child.style.letterSpacing}",
        )
    }

    // =========================================================================
    // ResolvedStyle pass-through for own-set value.
    // RED: the parser stub returns null so in practice .letterSpacing is never
    // set by parse; a direct Style(letterSpacing=7f) construction bypasses the
    // stub and exercises the resolved view. This confirms the downstream chain
    // carries whatever the parser eventually delivers.
    // =========================================================================

    @Test
    fun `ResolvedStyle passes through an explicitly set letter-spacing value`() {
        // Build a style directly so we bypass the parser stub.
        // If the resolved layer were to ignore or reset the field this would fail.
        val style = Style(letterSpacing = 7f)
        assertEquals(
            7f,
            ResolvedStyle(style).letterSpacing,
            "ResolvedStyle must return the own letterSpacing=7f unchanged; " +
                "got ${ResolvedStyle(style).letterSpacing}",
        )
    }

    // =========================================================================
    // TextFlattening.foldRunStyle — tspan letter-spacing layering.
    // GREEN-AT-SCAFFOLD: foldRunStyle already has letterSpacing = own ?: parent.
    // =========================================================================

    @Test
    fun `tspan with letter-spacing inside text propagates the tspan value to the run`() {
        // GREEN-AT-SCAFFOLD: foldRunStyle wire confirmed.
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(letterSpacing = 10f),
                    runs = persistentListOf(SvgTextRun.Text("spaced")),
                ),
            )
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size, "one tspan run must flatten to one resolved run")
        assertEquals(
            10f,
            out.single().style.letterSpacing,
            "tspan letterSpacing=10f must fold into the run's ResolvedTextStyle; " +
                "got ${out.single().style.letterSpacing}",
        )
    }

    @Test
    fun `tspan with no letter-spacing inherits the parent text element value`() {
        // GREEN-AT-SCAFFOLD: foldRunStyle inheritance wire confirmed.
        val parentStyle = Style(letterSpacing = 3f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(),
                    runs = persistentListOf(SvgTextRun.Text("inherited")),
                ),
            )
        val out = TextFlattening.flatten(runs, parentStyle, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size)
        assertEquals(
            3f,
            out.single().style.letterSpacing,
            "unset tspan must inherit parent's letterSpacing=3f via foldRunStyle; " +
                "got ${out.single().style.letterSpacing}",
        )
    }

    @Test
    fun `tspan explicit letter-spacing overrides the parent text element value`() {
        // GREEN-AT-SCAFFOLD: own wins.
        val parentStyle = Style(letterSpacing = 3f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(letterSpacing = 10f),
                    runs = persistentListOf(SvgTextRun.Text("override")),
                ),
            )
        val out = TextFlattening.flatten(runs, parentStyle, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size)
        assertEquals(
            10f,
            out.single().style.letterSpacing,
            "tspan own letterSpacing=10f must win over parent=3f via foldRunStyle; " +
                "got ${out.single().style.letterSpacing}",
        )
    }

    @Test
    fun `unset run in unset text resolves to 0f on the run via INITIAL seeding`() {
        // GREEN-AT-SCAFFOLD: INITIAL seeds letterSpacing=0f; foldRunStyle propagates it.
        val runs = persistentListOf(SvgTextRun.Text("plain"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size)
        assertEquals(
            0f,
            out.single().style.letterSpacing,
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
                    runs = persistentListOf(SvgTextRun.Text("wide")),
                ),
                SvgTextRun.Tspan(
                    style = Style(),
                    runs = persistentListOf(SvgTextRun.Text("normal")),
                ),
            )
        val out = TextFlattening.flatten(runs, parentStyle, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(2, out.size, "two tspan runs must flatten to two resolved runs")
        assertEquals(
            10f,
            out[0].style.letterSpacing,
            "first tspan own letterSpacing=10f; got ${out[0].style.letterSpacing}",
        )
        assertEquals(
            3f,
            out[1].style.letterSpacing,
            "second tspan inherits parent letterSpacing=3f; got ${out[1].style.letterSpacing}",
        )
    }
}
