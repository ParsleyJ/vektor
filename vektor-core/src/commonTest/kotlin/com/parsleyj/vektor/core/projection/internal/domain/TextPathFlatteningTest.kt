package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.TextPathPlacement
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TransformOrigin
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
        val found = doc.pathById(svgId = "p")
        assertNotNull(actual = found, message = "pathById must return the SvgPath for a known id; got null")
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
        assertNull(actual = doc.pathById(svgId = "missing"), message = "pathById must return null for an unknown id")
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
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "r")),
                    ),
            )
        assertNull(
            actual = doc.pathById(svgId = "r"),
            message = "pathById must return null when the id refers to a non-path element",
        )
    }

    // -------------------------------------------------------------------------
    // F1 — flattenRuns resolves path: textPath != null
    // -------------------------------------------------------------------------

    /**
     * A [SvgTextRun.TextPath] whose [SvgTextRun.TextPath.href] resolves to a
     * `<path>` in the document must produce [ResolvedTextRun]s whose
     * [textPath][com.parsleyj.vektor.scene.projection.ResolvedTextRun.textPath]
     * is non-null and whose
     * [TextPathPlacement.path] matches the referenced path's [PathData].
     */
    @Test
    fun `flattenRuns resolves the href to a TextPathPlacement`() {
        val pathData = straightLine()
        val svgPath = Build.path(d = pathData, id = "p")
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children =
                            persistentListOf(
                                svgPath,
                                Build.text(runs = persistentListOf(textPathRun(href = "p", content = "abc"))),
                            ),
                    ),
            )

        val runs = persistentListOf(textPathRun(href = "p", content = "abc"))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)

        assertEquals(expected = 1, actual = out.size, message = "expected one resolved run; got $out")
        val placement =
            out.single().textPath.let(block = ::assertNotNull)
        assertEquals(
            expected = pathData,
            actual = placement.path,
            message = "TextPathPlacement.path must equal the referenced path's PathData",
        )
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
        val offset = Length(value = 25f, unit = LengthUnit.USER)
        val doc = buildDocWithPath(id = "p")
        val runs =
            persistentListOf(
                SvgTextRun.TextPath(
                    href = "p",
                    startOffset = offset,
                    runs = persistentListOf(SvgTextRun.Text(content = "x")),
                ),
            )
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)

        assertEquals(expected = 1, actual = out.size, message = "expected one resolved run; got $out")
        val placement =
            out.single().textPath.let(block = ::assertNotNull)
        assertEquals(
            expected = offset,
            actual = placement.startOffset,
            message = "TextPathPlacement.startOffset must equal the model run's startOffset",
        )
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
        val offset = Length(value = 50f, unit = LengthUnit.PERCENT)
        val doc = buildDocWithPath(id = "p")
        val runs =
            persistentListOf(
                SvgTextRun.TextPath(
                    href = "p",
                    startOffset = offset,
                    runs = persistentListOf(SvgTextRun.Text(content = "x")),
                ),
            )
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)

        assertEquals(expected = 1, actual = out.size, message = "expected one resolved run; got $out")
        val placement =
            out.single().textPath.let(block = ::assertNotNull)
        assertEquals(
            expected = LengthUnit.PERCENT,
            actual = placement.startOffset.unit,
            message = "PERCENT startOffset must survive into TextPathPlacement",
        )
        assertEquals(expected = 50f, actual = placement.startOffset.value, message = "startOffset value must be 50")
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
        val shift = Affine.translate(tx = 10f, ty = 20f)
        val svgPath = Build.path(d = straightLine(), transform = shift, id = "shifted")
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(svgPath),
                    ),
            )
        val runs =
            persistentListOf(
                SvgTextRun.TextPath(href = "shifted", runs = persistentListOf(SvgTextRun.Text(content = "x"))),
            )
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)

        assertEquals(expected = 1, actual = out.size, message = "expected one resolved run; got $out")
        val placement =
            out.single().textPath.let(block = ::assertNotNull)
        assertEquals(
            expected = shift,
            actual = placement.pathTransform,
            message = "pathTransform must equal the referenced path's transform",
        )
    }

    @Test
    fun `the transform of the referenced path turns about its transform-origin`() {
        val origin =
            TransformOrigin(
                x = OriginComponent.Percent(fraction = 0.5f),
                y = OriginComponent.Len(length = Length(value = 20f, unit = LengthUnit.USER)),
            )
        val path =
            Build.path(
                d = straightLine(),
                transform = Affine.scale(sx = 3f, sy = 3f),
                id = "p",
                style = Style(transformOrigin = origin),
            )
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(path),
                    ),
            )
        val placement =
            TextFlattening
                .flatten(
                    runs = persistentListOf(textPathRun(href = "p", content = "x")),
                    rootStyle = Style.INITIAL,
                    doc = doc,
                    onIssue = NoopIssueSink,
                ).single()
                .textPath
                .let(block = ::assertNotNull)

        assertEquals(
            expected = Affine(a = 3f, b = 0f, c = 0f, d = 3f, e = -200f, f = -40f),
            actual = placement.pathTransform,
        )
    }

    @Test
    fun `a space beside a textPath is on the line or left out`() {
        val space = SvgTextRun.Text(content = " ")
        val path = textPathRun(href = "p", content = "on")
        val text =
            Build.text(
                runs =
                    persistentListOf(
                        SvgTextRun.Text(content = "a"),
                        space,
                        path,
                        space,
                        path,
                        space,
                        SvgTextRun.Text(content = "b"),
                    ),
            )
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = null,
                        children = persistentListOf(Build.path(d = straightLine(), id = "p"), text),
                    ),
            )

        val flattened = TextFlattening.flatten(text = text, doc = doc, onIssue = NoopIssueSink)
        assertEquals(expected = listOf("a", "on", "on", " ", "b"), actual = flattened.runs.map { it.content })
    }

    // -------------------------------------------------------------------------
    // F5 — resolution failure: missing href → runs with textPath null
    // -------------------------------------------------------------------------

    /**
     * A [SvgTextRun.TextPath] whose [SvgTextRun.TextPath.href] resolves to
     * nothing must still flatten the child content to runs — the content is
     * not silently dropped — but each run's
     * [textPath][com.parsleyj.vektor.scene.projection.ResolvedTextRun.textPath]
     * must be `null` (plain-baseline fallback).
     */
    @Test
    fun `textPath with missing href emits runs with textPath null`() {
        val doc = buildDocWithPath(id = "p")
        val runs =
            persistentListOf(
                SvgTextRun.TextPath(href = "nope", runs = persistentListOf(SvgTextRun.Text(content = "fallback"))),
            )
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)

        assertEquals(expected = 1, actual = out.size, message = "expected one run even with missing ref; got $out")
        assertNull(actual = out.single().textPath, message = "run for missing-ref textPath must have textPath == null")
        assertEquals(
            expected = "fallback",
            actual = out.single().content,
            message = "child text content must still be emitted",
        )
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
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(svgPath),
                    ),
            )
        val childRuns =
            persistentListOf<SvgTextRun>(
                SvgTextRun.Text(content = "hello"),
                SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text(content = "world"))),
            )
        val runs = persistentListOf(SvgTextRun.TextPath(href = "p", runs = childRuns))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)

        assertEquals(expected = 2, actual = out.size, message = "expected two resolved runs; got $out")
        val placements = out.map { it.textPath }
        placements.forEachIndexed { idx, placement ->
            assertNotNull(actual = placement, message = "run[$idx].textPath must be non-null; got $out")
        }
        // Both runs reference the same path geometry.
        assertEquals(
            expected = placements[0]?.path,
            actual = placements[1]?.path,
            message = "both runs must carry the same TextPathPlacement.path",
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
                            runs = persistentListOf(SvgTextRun.Text(content = "inside")),
                        ),
                    ),
            )
        // A <path> must exist so the doc is well-formed.
        val doc =
            Build.document(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                        children = persistentListOf(Build.path(d = straightLine(), id = "p"), textWithPath),
                    ),
            )

        // Flatten a Tref pointing to "t" — extractTextContent is exercised
        // transitively by the Tref arm.
        val runs = persistentListOf(SvgTextRun.Tref(href = "t"))
        val out = TextFlattening.flatten(runs = runs, rootStyle = Style.INITIAL, doc = doc, onIssue = NoopIssueSink)

        assertEquals(
            expected = 1,
            actual = out.size,
            message = "tref resolving to a text-with-textPath must emit one run; got $out",
        )
        assertEquals(
            expected = "inside",
            actual = out.single().content,
            message = "extracted content must include the TextPath child text",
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
        root =
            Build.svg(
                viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 60f),
                children = persistentListOf(Build.path(d = straightLine(), id = id)),
            ),
    )

/** A simple horizontal line path — 100 user units, sufficient for any offset test. */
private fun straightLine(): PathData =
    Build
        .path(
            block = {
                moveTo(x = 0f, y = 20f)
                lineTo(x = 100f, y = 20f)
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
        startOffset = Length(value = 0f, unit = LengthUnit.USER),
        runs = persistentListOf(SvgTextRun.Text(content = content)),
    )
