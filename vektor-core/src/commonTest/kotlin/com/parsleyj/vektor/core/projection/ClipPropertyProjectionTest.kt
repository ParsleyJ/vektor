package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.path.internal.ShapeGeometry
import com.parsleyj.vektor.core.projection.internal.ClipProjection
import com.parsleyj.vektor.core.style.ClipEdge
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.ClipValue
import com.parsleyj.vektor.core.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Projection contracts for the deprecated `clip="rect(…)"` property (MSK-3 #169).
 *
 * Tests drive [ClipProjection.resolveDeprecatedClip] directly (unit level) and
 * the full [BasicShapesProjectGeometry] pipeline (integration level).
 *
 * Pass-at-scaffold notes:
 * - [clip auto produces no clip] — PASSES at scaffold (stub returns null,
 *   which is the correct behaviour for Auto).
 * - [clip null produces no clip] — PASSES at scaffold (stub returns null for null clip).
 * - [clip on a rect shape is ignored] — PASSES at scaffold (stub returns null;
 *   retained as a guard that a future naive implementation doesn't break).
 *
 * RED tests (stub returns null for all Rect inputs):
 * - [rect clip synthesises the correct rect region]
 * - [all auto edges resolve to full reference-box rect]
 * - [image with rect clip projects to ImageLike carrying the clip definition]
 */
class ClipPropertyProjectionTest {
    /** Reference bounds for unit-level tests: origin (8,8), size 64×64. */
    private val refBounds = Rect(8f, 8f, 64f, 64f)

    // =========================================================================
    // resolveDeprecatedClip — unit-level geometry tests
    // =========================================================================

    /**
     * Geometry guard for a uniform 10-unit rect clip.
     *
     * `rect(10,10,10,10)` on `Rect(8,8,64,64)` (x=8, y=8, right=72, bottom=72):
     * - top offset 10 → y_top = 8 + 10 = 18
     * - right offset 10 → x_right = 72 − 10 = 62
     * - bottom offset 10 → y_bottom = 72 − 10 = 62
     * - left offset 10 → x_left = 8 + 10 = 18
     * → sharpRectPath(x=18, y=18, w=44, h=44)
     *
     * RED: stub always returns null; a correct implementation returns a
     * single-child [ClipDefinition] whose path matches the expected sharp rect.
     */
    @Test
    fun `rect clip synthesises the correct rect region`() {
        val offset = ClipEdge.Offset(Length(10f, LengthUnit.USER))
        val clip = ClipValue.Rect(top = offset, right = offset, bottom = offset, left = offset)
        val def =
            ClipProjection
                .resolveDeprecatedClip(clip, refBounds)
                .let(::assertNotNull)
        assertEquals(1, def.children.size, "a rect clip must produce exactly one ClipChild")
        assertNull(def.intersect, "a standalone rect clip has no chained intersect")
        val expected = ShapeGeometry.sharpRectPath(18f, 18f, 44f, 44f)
        assertEquals(
            expected,
            def.children.single().path,
            "rect(10,10,10,10) on Rect(8,8,64,64) must synthesise sharpRectPath(18,18,44,44); " +
                "left=8+10=18, top=8+10=18, right=72-10=62, bottom=72-10=62 → w=h=44",
        )
    }

    /**
     * All-auto edges resolve to the full reference-box rect.
     *
     * `rect(auto,auto,auto,auto)` on `Rect(8,8,64,64)`:
     * auto top → y=8, auto right → x_right=72, auto bottom → y_bottom=72, auto left → x=8
     * → sharpRectPath(8, 8, 64, 64)
     *
     * RED: stub returns null.
     */
    @Test
    fun `all auto edges resolve to full reference-box rect`() {
        val clip =
            ClipValue.Rect(
                top = ClipEdge.Auto,
                right = ClipEdge.Auto,
                bottom = ClipEdge.Auto,
                left = ClipEdge.Auto,
            )
        val def =
            ClipProjection
                .resolveDeprecatedClip(clip, refBounds)
                .let(::assertNotNull)
        val expected = ShapeGeometry.sharpRectPath(8f, 8f, 64f, 64f)
        assertEquals(
            expected,
            def.children.single().path,
            "rect(auto,auto,auto,auto) on Rect(8,8,64,64) must produce sharpRectPath(8,8,64,64) — " +
                "auto edges collapse to the viewport boundary",
        )
    }

    /**
     * `ClipValue.Auto` (the `auto`/`none` keyword) produces no clip.
     *
     * PASSES at scaffold (stub returns null, which is the correct behaviour for Auto).
     * Retained as a non-regression pin.
     */
    @Test
    fun `clip auto produces no clip`() {
        val result = ClipProjection.resolveDeprecatedClip(ClipValue.Auto, refBounds)
        assertNull(result, "ClipValue.Auto must resolve to null (no clip); got $result")
    }

    /**
     * A null `clip` (none/unset) produces no clip.
     *
     * PASSES at scaffold (stub returns null).
     * Retained as a non-regression pin.
     */
    @Test
    fun `clip null produces no clip`() {
        val result = ClipProjection.resolveDeprecatedClip(null, refBounds)
        assertNull(result, "null clip must resolve to null (no clip); got $result")
    }

    // =========================================================================
    // Full-pipeline integration tests
    // =========================================================================

    /**
     * An `<image>` with `clip="rect(…)"` projects to an [ImageLike] whose
     * [ImageLike.clip] is the synthesised rect [ClipDefinition].
     *
     * The image is 64×64 at (8,8); `clip="rect(10,10,10,10)"` produces
     * `sharpRectPath(18,18,44,44)` via [ClipProjection.resolveDeprecatedClip].
     *
     * RED: `projectImage` does not yet call [ClipProjection.resolveDeprecatedClip];
     * it only resolves `style.clipPath`. Until wired, `imageLike.clip` is null.
     */
    @Test
    fun `image with rect clip projects to ImageLike carrying the clip definition`() {
        val offset = ClipEdge.Offset(Length(10f, LengthUnit.USER))
        val clipValue = ClipValue.Rect(top = offset, right = offset, bottom = offset, left = offset)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(
                        href = ImageRef.Unresolved("data:x"),
                        x = 8f,
                        y = 8f,
                        width = 64f,
                        height = 64f,
                        style = Style(clip = clipValue),
                    )
                }
            }
        val pg = BasicShapesProjectGeometry()
        val renderables = pg(doc, { false }, null, NoopIssueSink)
        val root = assertIs<Container>(renderables.single())
        val imageLike = assertIs<ImageLike>(root.children.single())
        val clipDef = imageLike.clip.let(::assertNotNull)
        val expected = ShapeGeometry.sharpRectPath(18f, 18f, 44f, 44f)
        assertEquals(
            expected,
            clipDef.children.single().path,
            "image with clip=\"rect(10,10,10,10)\" at (8,8,64,64) must project to ImageLike with " +
                "clip = sharpRectPath(18,18,44,44)",
        )
    }

    /**
     * M1 regression guard: when a `<clipPath>` itself has a `clip-path` (chaining its
     * own `ownIntersect`), AND the `<image>` also carries a deprecated `clip="rect(...)"`,
     * the chain must retain ALL THREE regions:
     *   1. clipPathDefinition (from `#cp`, depth-0)
     *   2. clipPathDefinition.intersect (from `#cp2`, the chained clipPath's own clip)
     *   3. the deprecated rect, appended at the TAIL
     *
     * The bug: `clipPathDefinition.copy(intersect = deprecatedClip)` overwrites (2),
     * silently dropping the `#cp2` link. The fix appends via [appendIntersect].
     *
     * RED: overwrite code drops the `#cp2` link, so depth is 2 not 3.
     */
    @Test
    fun `chained clipPath intersect is preserved when deprecated rect clip is also present`() {
        val offset = ClipEdge.Offset(Length(5f, LengthUnit.USER))
        val rectClip = ClipValue.Rect(top = offset, right = offset, bottom = offset, left = offset)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        // #cp2: the innermost clipPath (no further chain)
                        clipPath(id = "cp2") { rect(x = 0f, y = 0f, width = 80f, height = 80f) }
                        // #cp: has its own clip-path="url(#cp2)" — so resolve() sets ownIntersect
                        clipPath(id = "cp", style = Style(clipPath = ClipPathValue.Ref("cp2"))) {
                            rect(x = 0f, y = 0f, width = 64f, height = 64f)
                        }
                    }
                    // image with BOTH clip-path="url(#cp)" AND clip="rect(5,5,5,5)"
                    image(
                        href = ImageRef.Unresolved("data:x"),
                        x = 8f,
                        y = 8f,
                        width = 64f,
                        height = 64f,
                        style = Style(clipPath = ClipPathValue.Ref("cp"), clip = rectClip),
                    )
                }
            }
        val pg = BasicShapesProjectGeometry()
        val renderables = pg(doc, { false }, null, NoopIssueSink)
        val root = assertIs<Container>(renderables.single())
        val imageLike = assertIs<ImageLike>(root.children.single())
        val clip0 = imageLike.clip.let(::assertNotNull)
        val clip1 =
            clip0.intersect.let(::assertNotNull).also {
                // clip1 = #cp2's definition; must not be dropped
            }
        val clip2 =
            clip1.intersect.let(::assertNotNull)
        // clip2 = the deprecated rect clip, appended at the tail
        assertNull(clip2.intersect, "deprecated rect clip must be the tail (no further intersect)")
        assertEquals(
            1,
            clip2.children.size,
            "the deprecated rect ClipDefinition must have exactly one child",
        )
    }

    /**
     * A `<rect>` element with `Style.clip` set is NOT clipped by the deprecated
     * rect-clip — `clip` currently only applies to `<image>`.
     *
     * A `<rect>` projects to a [PathLike]; its [PathLike.clip] must remain null
     * regardless of the `Style.clip` value.
     *
     * PASSES at scaffold (stub returns null; retained as a guard that a future
     * naive implementation does not apply rect-clip to non-image elements).
     */
    @Test
    fun `clip on a rect shape is ignored`() {
        val offset = ClipEdge.Offset(Length(5f, LengthUnit.USER))
        val clipValue = ClipValue.Rect(top = offset, right = offset, bottom = offset, left = offset)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 50f, height = 50f, style = Style(clip = clipValue))
                }
            }
        val pg = BasicShapesProjectGeometry()
        val renderables = pg(doc, { false }, null, NoopIssueSink)
        val root = assertIs<Container>(renderables.single())
        val pathLike = assertIs<PathLike>(root.children.single())
        assertNull(
            pathLike.clip,
            "the deprecated clip property must NOT apply to <rect> (PathLike) — currently applies to <image> only; " +
                "got clip=${pathLike.clip}",
        )
    }
}
