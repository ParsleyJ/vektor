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
 * Cascade and text-flattening tests for `text-decoration` (TXT-1).
 *
 * The production cascade ([InheritingCascadeStyle.resolveStyle]) and
 * [TextFlattening.foldRunStyle] already wire `textDecoration` via the
 * standard `own.textDecoration ?: inherited.textDecoration` pattern.
 * Those paths are **GREEN-at-scaffold** (marked below) because the
 * structural plumbing exists; they serve as regression guards confirming
 * the wiring is not accidentally removed.
 *
 * **Resolved-boundary defaulting (the `visibility` precedent):**
 * `textDecoration` is deliberately NOT seeded in [Style.INITIAL] — a `null`
 * propagates through the cascade so unset nodes preserve copy-on-write
 * identity (no rebuild). The `null → NONE` default lives at the resolved
 * boundary: [ResolvedStyle.textDecoration]. The test below pins that the
 * resolved view maps unset → [TextDecoration.NONE].
 *
 * Parser tests (RED there) drive all the "text-decoration parses
 * correctly and the full stack works end-to-end" cases.
 */
class TextDecorationCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset textDecoration → NONE via ResolvedStyle
    // (the `visibility` precedent — INITIAL is NOT seeded, so the raw cascaded
    // Style keeps null and unset nodes preserve CoW identity).
    // =========================================================================

    @Test
    fun `unset text-decoration on text element resolves to NONE when no parent sets it`() {
        // textDecoration is not seeded in Style.INITIAL (like visibility): the raw
        // cascaded style.textDecoration stays null so unset nodes are not rebuilt.
        // The null → NONE default lives at the resolved boundary (ResolvedStyle).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            TextDecoration.NONE,
            ResolvedStyle(child.style).textDecoration,
            "ResolvedStyle must default unset textDecoration to NONE; " +
                "got ${ResolvedStyle(child.style).textDecoration}",
        )
    }

    // =========================================================================
    // GREEN-AT-SCAFFOLD: cascade wiring is already in resolveStyle
    // These are regression guards — they must stay GREEN after the GREEN phase.
    // =========================================================================

    @Test
    fun `text-decoration inherits so a text child of a decorated parent resolves the decoration`() {
        // GREEN-AT-SCAFFOLD: resolveStyle already has textDecoration = own ?: inherited.
        // Confirms the cascade inheritance wire is intact.
        val underline = TextDecoration(underline = true, overline = false, lineThrough = false)
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(textDecoration = underline)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            underline,
            child.style.textDecoration,
            "text-decoration must inherit from parent (resolveStyle wire); got ${child.style.textDecoration}",
        )
    }

    @Test
    fun `text element explicit text-decoration wins over inherited parent decoration`() {
        // GREEN-AT-SCAFFOLD: own value wins via the ?. chain.
        val overline = TextDecoration(underline = false, overline = true, lineThrough = false)
        val lineThrough = TextDecoration(underline = false, overline = false, lineThrough = true)
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(textDecoration = overline)) {
                    text(x = 0f, y = 0f, style = Style(textDecoration = lineThrough)) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            lineThrough,
            child.style.textDecoration,
            "child's own textDecoration wins; expected lineThrough but got ${child.style.textDecoration}",
        )
    }

    // =========================================================================
    // TextFlattening.foldRunStyle — tspan decoration layering
    // GREEN-AT-SCAFFOLD: foldRunStyle already has textDecoration = own ?: parent.
    // =========================================================================

    @Test
    fun `tspan with line-through inside undecorated text yields lineThrough on the run`() {
        // GREEN-AT-SCAFFOLD: foldRunStyle wire confirmed.
        val lineThrough = TextDecoration(underline = false, overline = false, lineThrough = true)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(textDecoration = lineThrough),
                    runs = persistentListOf(SvgTextRun.Text("strikeout")),
                ),
            )
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size, "one tspan run must flatten to one resolved run")
        assertEquals(
            lineThrough,
            out.single().style.textDecoration,
            "tspan textDecoration=lineThrough must fold into the run's ResolvedTextStyle; " +
                "got ${out.single().style.textDecoration}",
        )
    }

    @Test
    fun `tspan with no decoration inside decorated text inherits the text element decoration`() {
        // GREEN-AT-SCAFFOLD: foldRunStyle inheritance wire confirmed.
        val underline = TextDecoration(underline = true, overline = false, lineThrough = false)
        val parentStyle = Style(textDecoration = underline)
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
            underline,
            out.single().style.textDecoration,
            "unset tspan must inherit parent's underline decoration via foldRunStyle; " +
                "got ${out.single().style.textDecoration}",
        )
    }

    @Test
    fun `tspan explicit decoration overrides the parent text element decoration`() {
        // GREEN-AT-SCAFFOLD: own wins.
        val underline = TextDecoration(underline = true, overline = false, lineThrough = false)
        val lineThrough = TextDecoration(underline = false, overline = false, lineThrough = true)
        val parentStyle = Style(textDecoration = underline)
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(textDecoration = lineThrough),
                    runs = persistentListOf(SvgTextRun.Text("override")),
                ),
            )
        val out = TextFlattening.flatten(runs, parentStyle, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size)
        assertEquals(
            lineThrough,
            out.single().style.textDecoration,
            "tspan own decoration must win over parent decoration via foldRunStyle; " +
                "got ${out.single().style.textDecoration}",
        )
    }

    @Test
    fun `undecorated run in undecorated text resolves to NONE on the run`() {
        // GREEN-AT-SCAFFOLD: resolvedTextStyle() defaults textDecoration to NONE via the
        // ResolvedTextStyle default parameter (textDecoration = TextDecoration.NONE).
        val runs = persistentListOf(SvgTextRun.Text("plain"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(1, out.size)
        assertEquals(
            TextDecoration.NONE,
            out.single().style.textDecoration,
            "a run with no decoration anywhere must carry NONE (ResolvedTextStyle default); " +
                "got ${out.single().style.textDecoration}",
        )
    }
}
