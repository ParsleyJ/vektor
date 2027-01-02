package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ClipProjection
import com.parsleyj.vektor.document.style.ClipEdge
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.ClipValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Projection contracts for the deprecated `clip="rect(…)"` property.
 *
 * Tests drive [ClipProjection.projectDeprecatedClip] directly (unit level) and
 * the full [BasicShapesProjectGeometry] pipeline (integration level).
 */
class ClipPropertyProjectionTest {
    /** Reference bounds for unit-level tests: origin (8,8), size 64×64. */
    private val refBounds = Rect(x = 8f, y = 8f, width = 64f, height = 64f)

    // =========================================================================
    // projectDeprecatedClip — unit-level geometry tests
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
     * Resolution yields a single-child [ClipDefinition] whose path matches the
     * expected sharp rect.
     */
    @Test
    fun `rect clip synthesises the correct rect region`() {
        val offset = ClipEdge.Offset(length = Length(value = 10f, unit = LengthUnit.USER))
        val clip = ClipValue.Rect(top = offset, right = offset, bottom = offset, left = offset)
        val def =
            ClipProjection
                .projectDeprecatedClip(clip = clip, refBounds = refBounds)
                .let(block = ::assertNotNull)
        assertEquals(
            expected = 1,
            actual = def.children.size,
            message = "a rect clip must produce exactly one ClipChild",
        )
        assertNull(actual = def.intersect, message = "a standalone rect clip has no chained intersect")
        val expected = ShapeGeometry.sharpRectPath(x = 18f, y = 18f, w = 44f, h = 44f)
        assertEquals(
            expected = expected,
            actual = def.children.single().path,
            message =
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
                .projectDeprecatedClip(clip = clip, refBounds = refBounds)
                .let(block = ::assertNotNull)
        val expected = ShapeGeometry.sharpRectPath(x = 8f, y = 8f, w = 64f, h = 64f)
        assertEquals(
            expected = expected,
            actual = def.children.single().path,
            message =
                "rect(auto,auto,auto,auto) on Rect(8,8,64,64) must produce sharpRectPath(8,8,64,64) — " +
                    "auto edges collapse to the viewport boundary",
        )
    }

    /**
     * `ClipValue.Auto` (the `auto`/`none` keyword) produces no clip.
     *
     * Retained as a non-regression pin.
     */
    @Test
    fun `clip auto produces no clip`() {
        val result = ClipProjection.projectDeprecatedClip(clip = ClipValue.Auto, refBounds = refBounds)
        assertNull(actual = result, message = "ClipValue.Auto must resolve to null (no clip); got $result")
    }

    /**
     * A null `clip` (none/unset) produces no clip.
     *
     * Retained as a non-regression pin.
     */
    @Test
    fun `clip null produces no clip`() {
        val result = ClipProjection.projectDeprecatedClip(clip = null, refBounds = refBounds)
        assertNull(actual = result, message = "null clip must resolve to null (no clip); got $result")
    }

    // =========================================================================
    // Full-pipeline integration tests
    // =========================================================================

    /**
     * An `<image>` with `clip="rect(…)"` projects to an [ImageLike] whose
     * [ImageLike.clip] is the synthesised rect [ClipDefinition].
     *
     * The image is 64×64 at (8,8); `clip="rect(10,10,10,10)"` produces
     * `sharpRectPath(18,18,44,44)` via [ClipProjection.projectDeprecatedClip].
     */
    @Test
    fun `image with rect clip projects to ImageLike carrying the clip definition`() {
        val offset = ClipEdge.Offset(length = Length(value = 10f, unit = LengthUnit.USER))
        val clipValue = ClipValue.Rect(top = offset, right = offset, bottom = offset, left = offset)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(
                        href = ImageRef.Unresolved(href = "data:x"),
                        x = 8f,
                        y = 8f,
                        width = 64f,
                        height = 64f,
                        style = Style(clip = clipValue),
                    )
                }
            }
        val pg = BasicShapesProjectGeometry()
        val renderables = pg(doc = doc, viewport = null, onIssue = NoopIssueSink)
        val root = assertIs<Container>(value = renderables.single())
        val imageLike = assertIs<ImageLike>(value = root.children.single())
        val clipDef = imageLike.clip.let(block = ::assertNotNull)
        val expected = ShapeGeometry.sharpRectPath(x = 18f, y = 18f, w = 44f, h = 44f)
        assertEquals(
            expected = expected,
            actual = clipDef.children.single().path,
            message =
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
     */
    @Test
    fun `chained clipPath intersect is preserved when deprecated rect clip is also present`() {
        val offset = ClipEdge.Offset(length = Length(value = 5f, unit = LengthUnit.USER))
        val rectClip = ClipValue.Rect(top = offset, right = offset, bottom = offset, left = offset)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        // #cp2: the innermost clipPath (no further chain)
                        clipPath(id = "cp2") { rect(x = 0f, y = 0f, width = 80f, height = 80f) }
                        // #cp: has its own clip-path="url(#cp2)" — so resolve() sets ownIntersect
                        clipPath(id = "cp", style = Style(clipPath = ClipPathValue.Ref(id = "cp2"))) {
                            rect(x = 0f, y = 0f, width = 64f, height = 64f)
                        }
                    }
                    // image with BOTH clip-path="url(#cp)" AND clip="rect(5,5,5,5)"
                    image(
                        href = ImageRef.Unresolved(href = "data:x"),
                        x = 8f,
                        y = 8f,
                        width = 64f,
                        height = 64f,
                        style = Style(clipPath = ClipPathValue.Ref(id = "cp"), clip = rectClip),
                    )
                }
            }
        val pg = BasicShapesProjectGeometry()
        val renderables = pg(doc = doc, viewport = null, onIssue = NoopIssueSink)
        val root = assertIs<Container>(value = renderables.single())
        val imageLike = assertIs<ImageLike>(value = root.children.single())
        val clip0 = imageLike.clip.let(block = ::assertNotNull)
        val clip1 =
            clip0.intersect.let(block = ::assertNotNull).also {
                // clip1 = #cp2's definition; must not be dropped
            }
        val clip2 =
            clip1.intersect.let(block = ::assertNotNull)
        // clip2 = the deprecated rect clip, appended at the tail
        assertNull(actual = clip2.intersect, message = "deprecated rect clip must be the tail (no further intersect)")
        assertEquals(
            expected = 1,
            actual = clip2.children.size,
            message = "the deprecated rect ClipDefinition must have exactly one child",
        )
    }

    /**
     * A `<rect>` element with `Style.clip` set is NOT clipped by the deprecated
     * rect-clip — `clip` currently only applies to `<image>`.
     *
     * A `<rect>` projects to a [PathLike]; its [PathLike.clip] must remain null
     * regardless of the `Style.clip` value.
     *
     * Retained as a guard that a future naive implementation does not apply
     * rect-clip to non-image elements.
     */
    @Test
    fun `clip on a rect shape is ignored`() {
        val offset = ClipEdge.Offset(length = Length(value = 5f, unit = LengthUnit.USER))
        val clipValue = ClipValue.Rect(top = offset, right = offset, bottom = offset, left = offset)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 50f, height = 50f, style = Style(clip = clipValue))
                }
            }
        val pg = BasicShapesProjectGeometry()
        val renderables = pg(doc = doc, viewport = null, onIssue = NoopIssueSink)
        val root = assertIs<Container>(value = renderables.single())
        val pathLike = assertIs<PathLike>(value = root.children.single())
        assertNull(
            actual = pathLike.clip,
            message =
                "the deprecated clip property must NOT apply to <rect> (PathLike) — currently applies to <image> only; " +
                    "got clip=${pathLike.clip}",
        )
    }
}
