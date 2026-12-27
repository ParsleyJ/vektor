package com.parsleyj.vektor.core.projection.internal.domain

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
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Projection / flattening tests for `<textPath>`.
 *
 * All tests drive [TextFlattening.flatten] at the model level — no parser
 * involved. Docs are constructed via [Build] so that [SvgDocument.elementsById]
 * is fully populated with id'd target elements. [SvgTextRun.TextPath] instances
 * are minted directly as model objects.
 */
class TextPathFlatteningTest {
    // -------------------------------------------------------------------------
    // D1 — pathById: known path id → SvgPath
    // -------------------------------------------------------------------------

    /**
     * A document containing `<path id="p" d="..."/>` must answer
     * `pathById("p")` with that [SvgPath] — NOT null.
     *
     * This test locks [SvgDocument.pathById]'s behaviour and ensures we can
     * use it in F1/F2.
     */
    @Test
    fun `pathById returns the SvgPath for a known id`() {
        val doc = buildDocWithPath(id = "p")
        val found = doc.pathById("p")
        assertNotNull(found, "pathById must return the SvgPath for a known id; got null")
    }

    // -------------------------------------------------------------------------
    // D2 — pathById: unknown id → null
    // -------------------------------------------------------------------------

    /**
     * `pathById("missing")` must return `null` without throwing.
     */
    @Test
    fun `pathById returns null for an unknown id`() {
        val doc = buildDocWithPath(id = "p")
        assertNull(doc.pathById("missing"), "pathById must return null for an unknown id")
    }

    // -------------------------------------------------------------------------
    // D3 — pathById: non-path element → null
    // -------------------------------------------------------------------------

    /**
     * `pathById("r")` where `"r"` refers to a `<rect>` must return `null`
     * — only `<path>` elements are valid textPath targets.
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
    // F1 — flattenRuns resolves path: textPath != null
    // -------------------------------------------------------------------------

    /**
     * A [SvgTextRun.TextPath] whose [SvgTextRun.TextPath.href] resolves to a
     * `<path>` in the document must produce [ResolvedTextRun]s whose
     * [textPath][com.parsleyj.vektor.core.projection.ResolvedTextRun.textPath]
     * is non-null and whose
     * [TextPathPlacement.path] matches the referenced path's [PathData].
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
    // F2 — startOffset carried into TextPathPlacement
    // -------------------------------------------------------------------------

    /**
     * The [SvgTextRun.TextPath.startOffset] carried by the model run must
     * survive into [TextPathPlacement.startOffset] unchanged.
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
    // F3 — percentage startOffset is carried
    // -------------------------------------------------------------------------

    /**
     * A `startOffset` with unit [LengthUnit.PERCENT] must also be carried
     * through to [TextPathPlacement.startOffset] without conversion — `%`
     * resolves against the path's total length at layout time, not here.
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
    // F4 — pathTransform is the referenced path's own transform
    // -------------------------------------------------------------------------

    /**
     * When the referenced `<path>` carries a non-identity `transform`,
     * that transform must be captured in [TextPathPlacement.pathTransform].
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

    @Test
    fun `the transform of the referenced path turns about its transform-origin`() {
        val origin = TransformOrigin(OriginComponent.Percent(0.5f), OriginComponent.Len(Length(20f, LengthUnit.USER)))
        val path =
            Build.path(
                d = straightLine(),
                transform = Affine.scale(3f, 3f),
                id = "p",
                style = Style(transformOrigin = origin),
            )
        val doc = Build.document(Build.svg(viewBox = Rect(0f, 0f, 200f, 60f), children = persistentListOf(path)))
        val placement =
            TextFlattening
                .flatten(persistentListOf(textPathRun("p", "x")), Style.INITIAL, doc, NoopIssueSink)
                .single()
                .textPath
                .let(::assertNotNull)

        assertEquals(Affine(3f, 0f, 0f, 3f, -200f, -40f), placement.pathTransform)
    }

    @Test
    fun `a space beside a textPath is on the line or left out`() {
        val space = SvgTextRun.Text(" ")
        val path = textPathRun("p", "on")
        val text = Build.text(runs = persistentListOf(SvgTextRun.Text("a"), space, path, space, path, space, SvgTextRun.Text("b")))
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(Build.path(d = straightLine(), id = "p"), text)))

        val flattened = TextFlattening.flatten(text, doc, NoopIssueSink)
        assertEquals(listOf("a", "on", "on", " ", "b"), flattened.runs.map { it.content })
    }

    // -------------------------------------------------------------------------
    // F5 — resolution failure: missing href → runs with textPath null
    // -------------------------------------------------------------------------

    /**
     * A [SvgTextRun.TextPath] whose [SvgTextRun.TextPath.href] resolves to
     * nothing must still flatten the child content to runs — the content is
     * not silently dropped — but each run's
     * [textPath][com.parsleyj.vektor.core.projection.ResolvedTextRun.textPath]
     * must be `null` (plain-baseline fallback).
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
    // F6 — multiple child runs all carry the placement
    // -------------------------------------------------------------------------

    /**
     * When a [SvgTextRun.TextPath] contains multiple child runs (e.g. a
     * [SvgTextRun.Text] and a [SvgTextRun.Tspan] with more text), EVERY
     * resolved run must carry the same non-null [TextPathPlacement].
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
    // E1 — extractTextContent includes textPath child text
    // -------------------------------------------------------------------------

    /**
     * [TextFlattening]'s `extractTextContent` (used by `<tref>` resolution)
     * must include the character data nested inside a [SvgTextRun.TextPath]
     * when extracting plain text from a `<text>`.
     *
     * `extractTextContent`'s TextPath arm recurses the child runs. This is a
     * characterisation lock.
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
