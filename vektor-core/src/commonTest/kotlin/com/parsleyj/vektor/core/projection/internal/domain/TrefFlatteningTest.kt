package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Flattening tests for `<tref>`.
 *
 * All tests drive [TextFlattening.flatten] at the model level —
 * independently of the parser.  Docs are constructed via [Build] so that
 * [SvgDocument.elementsById] is fully populated with id'd target elements.
 * [SvgTextRun.Tref] instances are minted directly as model objects (no
 * parser involved).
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
     * @covers SVG11.10.6.01
     */
    @Test
    fun `tref flattens to a resolved run with the targets text content`() {
        val doc = buildDocWithTarget(id = "t", content = "Hello")
        val runs = persistentListOf(SvgTextRun.Tref(href = "t"))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)
        assertEquals(expected = 1, actual = out.size, message = "expected one resolved run; got $out")
        assertEquals(
            expected = "Hello",
            actual = out.single().content,
            message = "content must equal the target's text",
        )
    }

    // -------------------------------------------------------------------------
    // F2 — own style wins; target style is ignored
    // -------------------------------------------------------------------------

    /**
     * When the tref carries its own `fill=black` and the parent context is
     * `fill=red`, the resolved run's fill colour must be the tref's own black
     * (neither the parent red nor any style from the target element).
     */
    @Test
    fun `tref uses its own folded style not the targets style`() {
        // Target carries a yellow fill; its style must NOT bleed into the result.
        val targetStyle = Style(fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 1f, b = 0f, a = 1f)))
        val targetText =
            Build.text(
                id = "t",
                runs = persistentListOf(SvgTextRun.Text(content = "World")),
                style = targetStyle,
            )
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(targetText),
                    ),
            )

        val parentStyle = Style(fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))) // red
        val trefStyle = Style(fill = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f))) // black
        val runs = persistentListOf(SvgTextRun.Tref(href = "t", style = trefStyle))
        val out = TextFlattening.flatten(runs = runs, rootStyle = parentStyle, doc = doc, onIssue = NoopIssueSink)
        assertEquals(expected = 1, actual = out.size, message = "expected one resolved run; got $out")
        val fill = out.single().style.fill
        assertEquals<ResolvedPaint>(
            expected = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
            actual = fill,
            message = "fill must be the tref's own black; got $fill",
        )
    }

    // -------------------------------------------------------------------------
    // F3 — forward reference: target defined after the tref in the doc
    // -------------------------------------------------------------------------

    /**
     * The id-map is built from the whole document; element order does NOT
     * affect resolution.  A `Tref` whose target `<text id="t">` appears
     * AFTER the tref's containing element in tree order must still resolve.
     */
    @Test
    fun `tref forward reference resolves`() {
        // "caller" text has no text content of its own — only the Tref run.
        val callerText = Build.text(x = 10f, y = 40f)
        // Target defined AFTER the caller in document order.
        val targetText =
            Build.text(
                id = "t",
                runs = persistentListOf(SvgTextRun.Text(content = "Hello")),
            )
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(callerText, targetText),
                    ),
            )
        val runs = persistentListOf(SvgTextRun.Tref(href = "t"))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)
        assertEquals(expected = 1, actual = out.size, message = "expected one resolved run from forward ref; got $out")
        assertEquals(expected = "Hello", actual = out.single().content)
    }

    // -------------------------------------------------------------------------
    // F4 — missing id → no run, no throw
    // -------------------------------------------------------------------------

    /**
     * A `Tref` whose [SvgTextRun.Tref.href] refers to an id that does not
     * exist in the document must produce no run and must NOT throw.
     */
    @Test
    fun `tref to a missing id resolves to no run without crashing`() {
        val doc = buildDocWithTarget(id = "other", content = "irrelevant")
        val runs = persistentListOf(SvgTextRun.Tref(href = "nope"))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)
        assertEquals(expected = emptyList(), actual = out, message = "missing ref must produce no run; got $out")
    }

    // -------------------------------------------------------------------------
    // F5 — self reference → no run, no crash
    // -------------------------------------------------------------------------

    /**
     * A `<text id="t">` whose run list contains `Tref(href="t")` (pointing
     * back to itself) must NOT cause infinite recursion or a stack overflow.
     * The cycle must be detected and the tref must contribute no run.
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
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(targetText),
                    ),
            )
        // Flatten the same self-referential run list against the doc.
        val out =
            TextFlattening.flatten(
                runs = selfRefRuns,
                rootStyle = Style.INITIAL,
                doc = doc,
                onIssue = NoopIssueSink,
            )
        assertEquals(
            expected = emptyList(),
            actual = out,
            message = "self-referential tref must produce no run; got $out",
        )
    }

    // -------------------------------------------------------------------------
    // F6 — nested chain: tref → target that contains another tref
    // -------------------------------------------------------------------------

    /**
     * `Tref(href="t1")` where `<text id="t1">` contains `Tref(href="t2")`,
     * and `<text id="t2">` contains `"Text"`.  The flatten must chain the
     * resolution and return `"Text"`.
     */
    @Test
    fun `nested tref pulls through the chain`() {
        val t1Runs = persistentListOf<SvgTextRun>(SvgTextRun.Tref(href = "t2"))
        val t1 = Build.text(id = "t1", runs = t1Runs)
        val t2 =
            Build.text(
                id = "t2",
                runs = persistentListOf(SvgTextRun.Text(content = "Text")),
            )
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(t1, t2),
                    ),
            )
        val runs = persistentListOf(SvgTextRun.Tref(href = "t1"))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)
        assertEquals(expected = 1, actual = out.size, message = "expected one resolved run from chained tref; got $out")
        assertEquals(
            expected = "Text",
            actual = out.single().content,
            message = "chained tref must resolve to t2's text",
        )
    }

    // -------------------------------------------------------------------------
    // F8 — display:none on tref → no run emitted
    // -------------------------------------------------------------------------

    /**
     * A `Tref` whose own [Style.display] is [Display.None] must be skipped
     * entirely — no resolved run is emitted — just like a `<tspan display="none">`.
     *
     * The [SvgTextRun.Tref] arm in [TextFlattening] applies the same
     * `display:none` guard as the Tspan arm.
     */
    @Test
    fun `tref with display none emits no run`() {
        val doc = buildDocWithTarget(id = "t", content = "Text")
        val runs = persistentListOf(SvgTextRun.Tref(href = "t", style = Style(display = Display.None)))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)
        assertEquals(
            expected = emptyList(),
            actual = out,
            message = "tref with display:none must emit no run; got $out",
        )
    }

    // -------------------------------------------------------------------------
    // F7 — target is a non-text element → no run
    // -------------------------------------------------------------------------

    /**
     * SVG 1.1 §10.7.1: `<tref>` may only reference a text-content element.
     * If the referenced element is not a `<text>` (e.g. a `<rect>`), the
     * tref must produce no run and must NOT throw.
     */
    @Test
    fun `tref to a non text element resolves to no run`() {
        val targetRect = Build.rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "r")
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(targetRect),
                    ),
            )
        val runs = persistentListOf(SvgTextRun.Tref(href = "r"))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)
        assertEquals(
            expected = emptyList<ResolvedTextRun>(),
            actual = out,
            message = "tref targeting a non-text element must produce no run; got $out",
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
            runs = persistentListOf(SvgTextRun.Text(content = content)),
        )
    return Build.document(
        root =
            Build.svg(
                viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                children = persistentListOf(targetText),
            ),
    )
}
