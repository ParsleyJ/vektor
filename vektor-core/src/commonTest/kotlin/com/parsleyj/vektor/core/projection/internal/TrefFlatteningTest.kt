package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Flattening RED tests for `<tref>` (TXT-13 #210).
 *
 * All tests drive [TextFlattening.flatten] at the model level —
 * independently of the parser.  Docs are constructed via [Build] so that
 * [SvgDocument.elementsById] is fully populated with id'd target elements.
 * [SvgTextRun.Tref] instances are minted directly as model objects (no
 * parser involved).
 *
 * ## RED reason
 *
 * The [SvgTextRun.Tref] arm in [TextFlattening]'s internal `flattenRuns`
 * is a stub that unconditionally emits `Unit` (nothing).  Every test that
 * expects resolved content gets an empty list instead — clear RED failure.
 *
 * ## GREEN-at-scaffold guards (documented — do NOT flip RED)
 *
 * - [tref to a missing id resolves to no run without crashing] — stub emits
 *   nothing; both stub and impl must return an empty list and NOT throw.
 * - [tref self reference resolves to no run without crashing] — stub emits
 *   nothing; impl must NOT hang or throw on the cycle.
 * - [tref to a non text element resolves to no run] — stub emits nothing;
 *   impl must also return an empty list and NOT throw.
 */
class TrefFlatteningTest {
    // -------------------------------------------------------------------------
    // F1 — basic resolution: tref pulls the target's text content
    // -------------------------------------------------------------------------

    /**
     * A single `Tref(href="t")` resolved against a doc containing
     * `<text id="t">Hello</text>` must produce one [ResolvedTextRun]
     * with content `"Hello"`.
     *
     * RED: stub emits nothing → empty list → assertEquals fails.
     * @covers SVG11.10.6.01
     */
    @Test
    fun `tref flattens to a resolved run with the targets text content`() {
        val doc = buildDocWithTarget(id = "t", content = "Hello")
        val runs = persistentListOf(SvgTextRun.Tref(href = "t"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)
        assertEquals(1, out.size, "expected one resolved run; got $out")
        assertEquals("Hello", out.single().content, "content must equal the target's text")
    }

    // -------------------------------------------------------------------------
    // F2 — own style wins; target style is ignored
    // -------------------------------------------------------------------------

    /**
     * When the tref carries its own `fill=black` and the parent context is
     * `fill=red`, the resolved run's fill colour must be the tref's own black
     * (neither the parent red nor any style from the target element).
     *
     * RED: stub emits nothing.
     */
    @Test
    fun `tref uses its own folded style not the targets style`() {
        // Target carries a yellow fill; its style must NOT bleed into the result.
        val targetStyle = Style(fill = Paint.Solid(Color.Resolved(1f, 1f, 0f, 1f)))
        val targetText =
            Build.text(
                id = "t",
                runs = persistentListOf(SvgTextRun.Text("World")),
                style = targetStyle,
            )
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(targetText),
                ),
            )

        val parentStyle = Style(fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))) // red
        val trefStyle = Style(fill = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f))) // black
        val runs = persistentListOf(SvgTextRun.Tref(href = "t", style = trefStyle))
        val out = TextFlattening.flatten(runs, parentStyle, doc, NoopIssueSink)
        assertEquals(1, out.size, "expected one resolved run; got $out")
        val fill = out.single().style.fill
        assertEquals(
            Color.Resolved(0f, 0f, 0f, 1f),
            fill,
            "fill must be the tref's own black; got $fill",
        )
    }

    // -------------------------------------------------------------------------
    // F3 — forward reference: target defined after the tref in the doc
    // -------------------------------------------------------------------------

    /**
     * The id-map is built from the whole document; element order does NOT
     * affect resolution.  A `Tref` whose target `<text id="t">` appears
     * AFTER the tref's containing element in tree order must still resolve.
     *
     * RED: stub emits nothing.
     */
    @Test
    fun `tref forward reference resolves`() {
        // "caller" text has no text content of its own — only the Tref run.
        val callerText = Build.text(x = 10f, y = 40f)
        // Target defined AFTER the caller in document order.
        val targetText =
            Build.text(
                id = "t",
                runs = persistentListOf(SvgTextRun.Text("Hello")),
            )
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(callerText, targetText),
                ),
            )
        val runs = persistentListOf(SvgTextRun.Tref(href = "t"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)
        assertEquals(1, out.size, "expected one resolved run from forward ref; got $out")
        assertEquals("Hello", out.single().content)
    }

    // -------------------------------------------------------------------------
    // F4 — missing id → no run, no throw (GREEN-at-scaffold guard)
    // -------------------------------------------------------------------------

    /**
     * A `Tref` whose [SvgTextRun.Tref.href] refers to an id that does not
     * exist in the document must produce no run and must NOT throw.
     *
     * GREEN-at-scaffold: stub emits nothing → passes.
     * After GREEN the impl must also return an empty list.
     */
    @Test
    fun `tref to a missing id resolves to no run without crashing`() {
        val doc = buildDocWithTarget(id = "other", content = "irrelevant")
        val runs = persistentListOf(SvgTextRun.Tref(href = "nope"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)
        assertEquals(emptyList(), out, "missing ref must produce no run; got $out")
    }

    // -------------------------------------------------------------------------
    // F5 — self reference → no run, no crash (GREEN-at-scaffold guard)
    // -------------------------------------------------------------------------

    /**
     * A `<text id="t">` whose run list contains `Tref(href="t")` (pointing
     * back to itself) must NOT cause infinite recursion or a stack overflow.
     * The cycle must be detected and the tref must contribute no run.
     *
     * GREEN-at-scaffold: stub emits nothing — no loop occurs.
     * After GREEN the impl must cycle-guard.
     *
     * Doc is built at model level so the `Tref` can live inside the id'd
     * `SvgText` without depending on the parser.
     */
    @Test
    fun `tref self reference resolves to no run without crashing`() {
        val selfRefRuns = persistentListOf<SvgTextRun>(SvgTextRun.Tref(href = "t"))
        val targetText = Build.text(id = "t", runs = selfRefRuns)
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(targetText),
                ),
            )
        // Flatten the same self-referential run list against the doc.
        val out = TextFlattening.flatten(selfRefRuns, Style.INITIAL, doc, NoopIssueSink)
        assertEquals(emptyList(), out, "self-referential tref must produce no run; got $out")
    }

    // -------------------------------------------------------------------------
    // F6 — nested chain: tref → target that contains another tref
    // -------------------------------------------------------------------------

    /**
     * `Tref(href="t1")` where `<text id="t1">` contains `Tref(href="t2")`,
     * and `<text id="t2">` contains `"Text"`.  The flatten must chain the
     * resolution and return `"Text"`.
     *
     * RED: stub emits nothing.
     */
    @Test
    fun `nested tref pulls through the chain`() {
        val t1Runs = persistentListOf<SvgTextRun>(SvgTextRun.Tref(href = "t2"))
        val t1 = Build.text(id = "t1", runs = t1Runs)
        val t2 =
            Build.text(
                id = "t2",
                runs = persistentListOf(SvgTextRun.Text("Text")),
            )
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(t1, t2),
                ),
            )
        val runs = persistentListOf(SvgTextRun.Tref(href = "t1"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)
        assertEquals(1, out.size, "expected one resolved run from chained tref; got $out")
        assertEquals("Text", out.single().content, "chained tref must resolve to t2's text")
    }

    // -------------------------------------------------------------------------
    // F8 — display:none on tref → no run emitted (TXT-13 #210 correctness bug)
    // -------------------------------------------------------------------------

    /**
     * A `Tref` whose own [Style.display] is [Display.None] must be skipped
     * entirely — no resolved run is emitted — just like a `<tspan display="none">`.
     *
     * RED: the [SvgTextRun.Tref] arm in [TextFlattening] is missing the
     * `display:none` guard present in the Tspan arm, so the tref currently
     * resolves and emits a run despite `display:none`.
     */
    @Test
    fun `tref with display none emits no run`() {
        val doc = buildDocWithTarget(id = "t", content = "Text")
        val runs = persistentListOf(SvgTextRun.Tref(href = "t", style = Style(display = Display.None)))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)
        assertEquals(emptyList(), out, "tref with display:none must emit no run; got $out")
    }

    // -------------------------------------------------------------------------
    // F7 — target is a non-text element → no run (GREEN-at-scaffold guard)
    // -------------------------------------------------------------------------

    /**
     * SVG 1.1 §10.7.1: `<tref>` may only reference a text-content element.
     * If the referenced element is not a `<text>` (e.g. a `<rect>`), the
     * tref must produce no run and must NOT throw.
     *
     * GREEN-at-scaffold: stub emits nothing → passes.
     * After GREEN the impl must also return an empty list.
     */
    @Test
    fun `tref to a non text element resolves to no run`() {
        val targetRect = Build.rect(0f, 0f, 10f, 10f, id = "r")
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(targetRect),
                ),
            )
        val runs = persistentListOf(SvgTextRun.Tref(href = "r"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)
        assertEquals(
            emptyList<ResolvedTextRun>(),
            out,
            "tref targeting a non-text element must produce no run; got $out",
        )
    }
}

// -------------------------------------------------------------------------
// Private helpers
// -------------------------------------------------------------------------

/**
 * Build a minimal [SvgDocument] containing one `<text id=[id]>[content]</text>`
 * at the root level.  Used by tests that only need a simple, single-target doc.
 */
private fun buildDocWithTarget(
    id: String,
    content: String,
): SvgDocument {
    val targetText =
        Build.text(
            id = id,
            runs = persistentListOf(SvgTextRun.Text(content)),
        )
    return Build.document(
        Build.svg(
            viewBox = Rect(0f, 0f, 200f, 60f),
            children = persistentListOf(targetText),
        ),
    )
}
