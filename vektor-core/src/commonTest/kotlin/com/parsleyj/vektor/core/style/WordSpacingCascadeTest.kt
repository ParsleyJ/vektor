package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.projection.internal.domain.TextFlattening
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Cascade and text-flattening tests for `word-spacing`.
 *
 * **Design notes:**
 *
 * `wordSpacing` IS seeded in [Style.INITIAL] as `0f` — the same pattern as
 * [letterSpacing] (not the null-propagation pattern of [textDecoration]).
 * The cascade root therefore always carries a concrete `0f`, so the cascade
 * inheritance wire works the same way as font-size/letter-spacing.
 *
 * Cascade inheritance and [TextFlattening.foldRunStyle] are wired via
 * `own.wordSpacing ?: inherited.wordSpacing` in the production code, so:
 *
 * - Tests that exercise the cascade inheritance wire serve as regression
 *   guards over that structural plumbing.
 *
 * - Tests that read `ResolvedStyle.wordSpacing` on an **unset** node pin the
 *   INITIAL seed: the value is 0f even without a parse.
 *
 * One test at this layer pins that [ResolvedStyle] passes through an own-set
 * `wordSpacing` value: a direct `Style(wordSpacing = 7f)` construction
 * exercises the resolved view in isolation. This confirms the downstream
 * chain carries whatever value the parser delivers.
 *
 * Parser tests drive the "word-spacing parses correctly and the full stack
 * works end-to-end" cases.
 */
class WordSpacingCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset wordSpacing → 0f
    // INITIAL seeds wordSpacing = 0f, so ResolvedStyle always returns 0f for an
    // unset node. This is a regression guard.
    // =========================================================================

    @Test
    fun `unset word-spacing on text element resolves to 0f when no parent sets it`() {
        // INITIAL seeds wordSpacing = 0f.
        // ResolvedStyle.wordSpacing returns style.wordSpacing ?: 0f.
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
            ResolvedStyle(child.style).wordSpacing,
            "ResolvedStyle must default unset wordSpacing to 0f; " +
                "got ${ResolvedStyle(child.style).wordSpacing}",
        )
    }

    // =========================================================================
    // Own value wins over inherited.
    // resolveStyle has wordSpacing = own ?: inherited.
    // =========================================================================

    @Test
    fun `text element with own word-spacing wins over inherited parent value`() {
        // Own value wins via the ?: chain.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(wordSpacing = 3f)) {
                    text(x = 0f, y = 0f, style = Style(wordSpacing = 10f)) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            10f,
            child.style.wordSpacing,
            "own wordSpacing=10f must win over parent wordSpacing=3f; " +
                "got ${child.style.wordSpacing}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's resolved value.
    // Confirms the resolveStyle wire.
    // =========================================================================

    @Test
    fun `unset text child inherits word-spacing from parent svg element`() {
        // Confirms the wordSpacing = own ?: inherited wire.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(wordSpacing = 5f)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            5f,
            child.style.wordSpacing,
            "text must inherit wordSpacing=5f from parent svg; got ${child.style.wordSpacing}",
        )
    }

    // =========================================================================
    // ResolvedStyle pass-through for own-set value.
    // A direct Style(wordSpacing=7f) construction exercises the resolved view
    // in isolation. This confirms the downstream chain carries whatever the
    // parser delivers.
    // =========================================================================

    @Test
    fun `ResolvedStyle passes through an explicitly set word-spacing value`() {
        // Build a style directly so the resolved view is exercised in isolation.
        // If the resolved layer were to ignore or reset the field this would fail.
        val style = Style(wordSpacing = 7f)
        assertEquals(
            7f,
            ResolvedStyle(style).wordSpacing,
            "ResolvedStyle must return the own wordSpacing=7f unchanged; " +
                "got ${ResolvedStyle(style).wordSpacing}",
        )
    }

    // =========================================================================
    // TextFlattening.foldRunStyle — tspan word-spacing layering.
    // foldRunStyle has wordSpacing = own ?: parent.
    // =========================================================================

    @Test
    fun `tspan with word-spacing inside text propagates the tspan value to the run`() {
        // Confirms the foldRunStyle wire.
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(wordSpacing = 10f),
                    runs = persistentListOf(SvgTextRun.Text("hello world")),
                ),
            )
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size, "one tspan run must flatten to one resolved run")
        assertEquals(
            10f,
            out.single().style.wordSpacing,
            "tspan wordSpacing=10f must fold into the run's ResolvedTextStyle; " +
                "got ${out.single().style.wordSpacing}",
        )
    }

    @Test
    fun `tspan with no word-spacing inherits the parent text element value`() {
        // Confirms the foldRunStyle inheritance wire.
        val parentStyle = Style(wordSpacing = 3f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(),
                    runs = persistentListOf(SvgTextRun.Text("inherited words")),
                ),
            )
        val out = TextFlattening.flatten(runs, parentStyle, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size)
        assertEquals(
            3f,
            out.single().style.wordSpacing,
            "unset tspan must inherit parent's wordSpacing=3f via foldRunStyle; " +
                "got ${out.single().style.wordSpacing}",
        )
    }

    @Test
    fun `tspan explicit word-spacing overrides the parent text element value`() {
        // Own wins.
        val parentStyle = Style(wordSpacing = 3f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(wordSpacing = 10f),
                    runs = persistentListOf(SvgTextRun.Text("override words")),
                ),
            )
        val out = TextFlattening.flatten(runs, parentStyle, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size)
        assertEquals(
            10f,
            out.single().style.wordSpacing,
            "tspan own wordSpacing=10f must win over parent=3f via foldRunStyle; " +
                "got ${out.single().style.wordSpacing}",
        )
    }

    @Test
    fun `unset run in unset text resolves to 0f on the run via INITIAL seeding`() {
        // INITIAL seeds wordSpacing=0f; foldRunStyle propagates it.
        val runs = persistentListOf(SvgTextRun.Text("plain words"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size)
        assertEquals(
            0f,
            out.single().style.wordSpacing,
            "a run with no spacing anywhere must carry 0f (from INITIAL seed); " +
                "got ${out.single().style.wordSpacing}",
        )
    }

    @Test
    fun `mixed-spacing tspan with own word-spacing and sibling tspan without it`() {
        // A two-tspan text: first tspan has wordSpacing=10, second has none.
        // First run sees 10f (own); second run inherits 3f from the parent text.
        val parentStyle = Style(wordSpacing = 3f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(wordSpacing = 10f),
                    runs = persistentListOf(SvgTextRun.Text("wide words")),
                ),
                SvgTextRun.Tspan(
                    style = Style(),
                    runs = persistentListOf(SvgTextRun.Text("normal words")),
                ),
            )
        val out = TextFlattening.flatten(runs, parentStyle, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(2, out.size, "two tspan runs must flatten to two resolved runs")
        assertEquals(
            10f,
            out[0].style.wordSpacing,
            "first tspan own wordSpacing=10f; got ${out[0].style.wordSpacing}",
        )
        assertEquals(
            3f,
            out[1].style.wordSpacing,
            "second tspan inherits parent wordSpacing=3f; got ${out[1].style.wordSpacing}",
        )
    }

    // =========================================================================
    // Inheritance key behavioral assertion: tspan with no word-spacing inherits
    // from its containing text element.
    // This is a regression guard over that wiring.
    // =========================================================================

    @Test
    fun `text with word-spacing 12 and unset tspan child carries word-spacing 12 on the run`() {
        // The key inheritance test: a <text word-spacing=12> containing a child
        // <tspan> with no word-spacing — the child's flattened run must carry 12f.
        val textStyle = Style(wordSpacing = 12f)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(),
                    runs = persistentListOf(SvgTextRun.Text("inherited text")),
                ),
            )
        val out = TextFlattening.flatten(runs, textStyle, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size, "one tspan must flatten to one run")
        assertEquals(
            12f,
            out.single().style.wordSpacing,
            "unset tspan child of text wordSpacing=12f must carry 12f on the run; " +
                "got ${out.single().style.wordSpacing}",
        )
    }
}
