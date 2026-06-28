package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Projection / flattening RED tests for `<textPath>` (TXT-8 #73).
 *
 * All tests drive [TextFlattening.flatten] at the model level — no parser
 * involved. Docs are constructed via [Build] so that [SvgDocument.elementsById]
 * is fully populated with id'd target elements. [SvgTextRun.TextPath] instances
 * are minted directly as model objects.
 *
 * ## RED reason for on-path tests
 *
 * The [SvgTextRun.TextPath] arm in [TextFlattening]'s internal [flattenRuns]
 * is a TODO placeholder: it recurses the child runs onto the STRAIGHT baseline
 * without resolving the path, so every emitted [ResolvedTextRun] has
 * `textPath == null`. Tests that assert `textPath != null` fail RED with a
 * `AssertionError` ("expected non-null but was null").
 *
 * ## GREEN-at-scaffold guards (documented — do NOT flip RED)
 *
 * - [pathById returns the SvgPath for a known id] — pathById is already real.
 * - [pathById returns null for an unknown id] — pathById is already real.
 * - [pathById returns null for a non-path id] — pathById is already real.
 * - [textPath child content is extracted by extractTextContent] — the
 *   extractTextContent arm for TextPath already recurses the child runs.
 * - [textPath with missing href emits runs with textPath null] — the placeholder
 *   arm recurses children; missing-ref → textPath null is the same result as the
 *   final impl must produce, so this passes under both stub and impl.
 */
class TextPathFlatteningTest {
    // -------------------------------------------------------------------------
    // D1 — pathById: known path id → SvgPath (GREEN-at-scaffold guard)
    // -------------------------------------------------------------------------

    /**
     * A document containing `<path id="p" d="..."/>` must answer
     * `pathById("p")` with that [SvgPath] — NOT null.
     *
     * GREEN-at-scaffold: [SvgDocument.pathById] is already fully implemented.
     * This test locks its behaviour and ensures we can use it in F1/F2.
     */
    @Test
    fun `pathById returns the SvgPath for a known id`() {
        val doc = buildDocWithPath(id = "p")
        val found = doc.pathById("p")
        assertNotNull(found, "pathById must return the SvgPath for a known id; got null")
    }

    // -------------------------------------------------------------------------
    // D2 — pathById: unknown id → null (GREEN-at-scaffold guard)
    // -------------------------------------------------------------------------

    /**
     * `pathById("missing")` must return `null` without throwing.
     *
     * GREEN-at-scaffold: pathById is already real.
     */
    @Test
    fun `pathById returns null for an unknown id`() {
        val doc = buildDocWithPath(id = "p")
        assertNull(doc.pathById("missing"), "pathById must return null for an unknown id")
    }

    // -------------------------------------------------------------------------
    // D3 — pathById: non-path element → null (GREEN-at-scaffold guard)
    // -------------------------------------------------------------------------

    /**
     * `pathById("r")` where `"r"` refers to a `<rect>` must return `null`
     * — only `<path>` elements are valid textPath targets in v1 scope.
     *
     * GREEN-at-scaffold: pathById is already real.
     */
    @Test
    fun `pathById returns null for a non-path id`() {
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(Build.rect(0f, 0f, 10f, 10f, id = "r")),
                ),
            )
        assertNull(doc.pathById("r"), "pathById must return null when the id refers to a non-path element")
    }

    // -------------------------------------------------------------------------
    // F1 — flattenRuns resolves path: textPath != null (RED)
    // -------------------------------------------------------------------------

    /**
     * A [SvgTextRun.TextPath] whose [SvgTextRun.TextPath.href] resolves to a
     * `<path>` in the document must produce [ResolvedTextRun]s whose
     * [textPath][com.parsleyj.vektor.core.projection.ResolvedTextRun.textPath]
     * is non-null and whose
     * [TextPathPlacement.path] matches the referenced path's [PathData].
     *
     * RED: the placeholder arm passes `textPath == null` for every emitted run.
     * `assertNotNull(run.textPath, ...)` fails.
     */
    @Test
    fun `flattenRuns resolves the href to a TextPathPlacement`() {
        val pathData = straightLine()
        val svgPath = Build.path(d = pathData, id = "p")
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children =
                        persistentListOf(
                            svgPath,
                            Build.text(runs = persistentListOf(textPathRun("p", "abc"))),
                        ),
                ),
            )

        val runs = persistentListOf(textPathRun("p", "abc"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)

        assertEquals(1, out.size, "expected one resolved run; got $out")
        val placement =
            out.single().textPath.let(::assertNotNull)
        assertEquals(pathData, placement.path, "TextPathPlacement.path must equal the referenced path's PathData")
    }

    // -------------------------------------------------------------------------
    // F2 — startOffset carried into TextPathPlacement (RED)
    // -------------------------------------------------------------------------

    /**
     * The [SvgTextRun.TextPath.startOffset] carried by the model run must
     * survive into [TextPathPlacement.startOffset] unchanged.
     *
     * RED: textPath is null at scaffold, so `placement.startOffset` cannot be
     * accessed at all.
     */
    @Test
    fun `flattenRuns carries startOffset into TextPathPlacement`() {
        val offset = Length(25f, LengthUnit.USER)
        val doc = buildDocWithPath(id = "p")
        val runs = persistentListOf(SvgTextRun.TextPath(href = "p", startOffset = offset, runs = persistentListOf(SvgTextRun.Text("x"))))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)

        assertEquals(1, out.size, "expected one resolved run; got $out")
        val placement =
            out.single().textPath.let(::assertNotNull)
        assertEquals(offset, placement.startOffset, "TextPathPlacement.startOffset must equal the model run's startOffset")
    }

    // -------------------------------------------------------------------------
    // F3 — percentage startOffset is carried (RED)
    // -------------------------------------------------------------------------

    /**
     * A `startOffset` with unit [LengthUnit.PERCENT] must also be carried
     * through to [TextPathPlacement.startOffset] without conversion — `%`
     * resolves against the path's total length at layout time, not here.
     *
     * RED: textPath is null at scaffold.
     */
    @Test
    fun `flattenRuns carries PERCENT startOffset into TextPathPlacement`() {
        val offset = Length(50f, LengthUnit.PERCENT)
        val doc = buildDocWithPath(id = "p")
        val runs = persistentListOf(SvgTextRun.TextPath(href = "p", startOffset = offset, runs = persistentListOf(SvgTextRun.Text("x"))))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)

        assertEquals(1, out.size, "expected one resolved run; got $out")
        val placement =
            out.single().textPath.let(::assertNotNull)
        assertEquals(LengthUnit.PERCENT, placement.startOffset.unit, "PERCENT startOffset must survive into TextPathPlacement")
        assertEquals(50f, placement.startOffset.value, "startOffset value must be 50")
    }

    // -------------------------------------------------------------------------
    // F4 — pathTransform is the referenced path's own transform (RED)
    // -------------------------------------------------------------------------

    /**
     * When the referenced `<path>` carries a non-identity `transform`,
     * that transform must be captured in [TextPathPlacement.pathTransform].
     *
     * RED: textPath is null at scaffold.
     */
    @Test
    fun `flattenRuns captures the referenced paths transform in pathTransform`() {
        val shift = Affine.translate(10f, 20f)
        val svgPath = Build.path(d = straightLine(), transform = shift, id = "shifted")
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(svgPath),
                ),
            )
        val runs = persistentListOf(SvgTextRun.TextPath(href = "shifted", runs = persistentListOf(SvgTextRun.Text("x"))))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)

        assertEquals(1, out.size, "expected one resolved run; got $out")
        val placement =
            out.single().textPath.let(::assertNotNull)
        assertEquals(shift, placement.pathTransform, "pathTransform must equal the referenced path's transform")
    }

    // -------------------------------------------------------------------------
    // F5 — resolution failure: missing href → runs with textPath null
    //         (GREEN-at-scaffold guard)
    // -------------------------------------------------------------------------

    /**
     * A [SvgTextRun.TextPath] whose [SvgTextRun.TextPath.href] resolves to
     * nothing must still flatten the child content to runs — the content is
     * not silently dropped — but each run's
     * [textPath][com.parsleyj.vektor.core.projection.ResolvedTextRun.textPath]
     * must be `null` (plain-baseline fallback).
     *
     * GREEN-at-scaffold: the placeholder arm already recurses children onto the
     * straight baseline with textPath == null.  The impl must match this
     * behaviour for missing references.
     */
    @Test
    fun `textPath with missing href emits runs with textPath null`() {
        val doc = buildDocWithPath(id = "p")
        val runs =
            persistentListOf(
                SvgTextRun.TextPath(href = "nope", runs = persistentListOf(SvgTextRun.Text("fallback"))),
            )
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)

        assertEquals(1, out.size, "expected one run even with missing ref; got $out")
        assertNull(out.single().textPath, "run for missing-ref textPath must have textPath == null")
        assertEquals("fallback", out.single().content, "child text content must still be emitted")
    }

    // -------------------------------------------------------------------------
    // F6 — multiple child runs all carry the placement (RED)
    // -------------------------------------------------------------------------

    /**
     * When a [SvgTextRun.TextPath] contains multiple child runs (e.g. a
     * [SvgTextRun.Text] and a [SvgTextRun.Tspan] with more text), EVERY
     * resolved run must carry the same non-null [TextPathPlacement].
     *
     * RED: textPath == null in placeholder.
     */
    @Test
    fun `all child runs of a textPath carry the same TextPathPlacement`() {
        val pathData = straightLine()
        val svgPath = Build.path(d = pathData, id = "p")
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(svgPath),
                ),
            )
        val childRuns =
            persistentListOf<SvgTextRun>(
                SvgTextRun.Text("hello"),
                SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text("world"))),
            )
        val runs = persistentListOf(SvgTextRun.TextPath(href = "p", runs = childRuns))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)

        assertEquals(2, out.size, "expected two resolved runs; got $out")
        val placements = out.map { it.textPath }
        placements.forEachIndexed { idx, placement ->
            assertNotNull(placement, "run[$idx].textPath must be non-null; got $out")
        }
        // Both runs reference the same path geometry.
        assertEquals(
            placements[0]?.path,
            placements[1]?.path,
            "both runs must carry the same TextPathPlacement.path",
        )
    }

    // -------------------------------------------------------------------------
    // E1 — extractTextContent includes textPath child text (GREEN-at-scaffold guard)
    // -------------------------------------------------------------------------

    /**
     * [TextFlattening]'s `extractTextContent` (used by `<tref>` resolution)
     * must include the character data nested inside a [SvgTextRun.TextPath]
     * when extracting plain text from a `<text>`.
     *
     * GREEN-at-scaffold: `extractTextContent`'s TextPath arm already recurses
     * the child runs. This is a characterisation lock.
     */
    @Test
    fun `textPath child content is extracted by extractTextContent via tref`() {
        // Build a <text id="t"> whose runs contain a TextPath with "inside".
        val textWithPath =
            Build.text(
                id = "t",
                runs =
                    persistentListOf(
                        SvgTextRun.TextPath(
                            href = "p",
                            runs = persistentListOf(SvgTextRun.Text("inside")),
                        ),
                    ),
            )
        // A <path> must exist so the doc is well-formed.
        val doc =
            Build.document(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 60f),
                    children = persistentListOf(Build.path(d = straightLine(), id = "p"), textWithPath),
                ),
            )

        // Flatten a Tref pointing to "t" — extractTextContent is exercised
        // transitively by the Tref arm.
        val runs = persistentListOf(SvgTextRun.Tref(href = "t"))
        val out = TextFlattening.flatten(runs, Style.INITIAL, doc, NoopIssueSink)

        assertEquals(1, out.size, "tref resolving to a text-with-textPath must emit one run; got $out")
        assertEquals(
            "inside",
            out.single().content,
            "extracted content must include the TextPath child text",
        )
    }
}

// -------------------------------------------------------------------------
// Private helpers
// -------------------------------------------------------------------------

/**
 * Build a minimal [SvgDocument] containing one `<path id=[id]>` that
 * traces a 100-unit horizontal line at y=20.
 */
private fun buildDocWithPath(id: String): SvgDocument =
    Build.document(
        Build.svg(
            viewBox = Rect(0f, 0f, 200f, 60f),
            children = persistentListOf(Build.path(d = straightLine(), id = id)),
        ),
    )

/** A simple horizontal line path — 100 user units, sufficient for any offset test. */
private fun straightLine(): PathData =
    Build
        .path(
            block = {
                moveTo(0f, 20f)
                lineTo(100f, 20f)
                close()
            },
        ).d

/**
 * Build a [SvgTextRun.TextPath] referencing [href] with a single literal
 * [SvgTextRun.Text] child containing [content].  Default startOffset = 0 user units.
 */
private fun textPathRun(
    href: String,
    content: String,
): SvgTextRun.TextPath =
    SvgTextRun.TextPath(
        href = href,
        startOffset = Length(0f, LengthUnit.USER),
        runs = persistentListOf(SvgTextRun.Text(content)),
    )
