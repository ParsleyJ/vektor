package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Direct unit contracts for [ShapeProjection]: drives
 * [ShapeProjection.circle] against a test-built
 * [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope] whose injected
 * `NodeLowering` stubs the only re-entry point a leaf shape can trigger —
 * `clip-path` reference resolution via [ClipProjection].
 *
 * Covers geometry lowering (degenerate radius guard), the hybrid
 * element-opacity fold rule documented on
 * [ShapeProjection]'s private `pathLike` assembler, and the clip-path
 * re-entry contract (mode + visited threading).
 */
class ShapeProjectionTest {
    // ---- shape-circle-basic -----------------------------------------------------

    @Test
    fun `a positive-radius circle projects to a PathLike with the expected path and bounds`() {
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f)
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)

        val result = ShapeProjection.circle(node = node, scope = scope).let(block = ::assertNotNull).node

        assertEquals(
            expected = ShapeGeometry.ellipsePath(cx = 5f, cy = 5f, rx = 3f, ry = 3f),
            actual = result.path,
            message = "circle path must be the ellipse path at (cx, cy, r, r)",
        )
        assertEquals(
            expected = Rect(x = 2f, y = 2f, width = 6f, height = 6f),
            actual = result.bounds,
            message = "geometry bounds must be (cx-r, cy-r, 2r, 2r)",
        )
    }

    @Test
    fun `a non-positive radius circle projects to null`() {
        val node = Build.circle(cx = 5f, cy = 5f, r = 0f)
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)

        assertNull(actual = ShapeProjection.circle(node = node, scope = scope), message = "r <= 0 must render nothing")
    }

    // ---- shape-opacity-fold ------------------------------------------------------

    @Test
    fun `element opacity folds into the sole paint's alpha when only fill paints`() {
        val style =
            Style(
                fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                stroke = Paint.None,
                opacity = 0.5f,
            )
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f, style = style)
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)

        val result = ShapeProjection.circle(node = node, scope = scope).let(block = ::assertNotNull).node

        assertEquals(
            expected = 1f,
            actual = result.opacity,
            message = "PathLike.opacity stays 1 when opacity folds into the single paint",
        )
        val fill = assertIs<ResolvedPaint.Solid>(value = result.fill, message = "fill must resolve to a Solid paint")
        assertEquals(
            expected = 0.5f,
            actual = fill.color.a,
            absoluteTolerance = 0.001f,
            message = "the folded alpha must equal the element opacity",
        )
    }

    @Test
    fun `both fill and stroke paints with opacity below 1 carry PathLike opacity uncomposited`() {
        val style =
            Style(
                fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)),
                strokeWidth = 1f,
                opacity = 0.5f,
            )
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f, style = style)
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)

        val result = ShapeProjection.circle(node = node, scope = scope).let(block = ::assertNotNull).node

        assertEquals(
            expected = 0.5f,
            actual = result.opacity,
            message = "opacity must carry uncomposited on PathLike when both fill and stroke paint",
        )
        val fill = assertIs<ResolvedPaint.Solid>(value = result.fill, message = "fill must resolve to a Solid paint")
        assertEquals(
            expected = 1f,
            actual = fill.color.a,
            absoluteTolerance = 0.001f,
            message = "fill alpha must stay unmultiplied when opacity is carried on PathLike",
        )
    }

    @Test
    fun `a filter reference forces the opacity carry even with a single paint`() {
        val style =
            Style(
                fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                stroke = Paint.None,
                opacity = 0.5f,
                filter = FilterValue.Inline(primitives = persistentListOf()),
            )
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f, style = style)
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc = doc)

        val result = ShapeProjection.circle(node = node, scope = scope).let(block = ::assertNotNull).node

        assertEquals(
            expected = 0.5f,
            actual = result.opacity,
            message = "a filter reference must force the opacity carry regardless of paint count",
        )
        val fill = assertIs<ResolvedPaint.Solid>(value = result.fill, message = "fill must resolve to a Solid paint")
        assertEquals(
            expected = 1f,
            actual = fill.color.a,
            absoluteTolerance = 0.001f,
            message = "fill alpha must stay unmultiplied when a filter forces the carry",
        )
    }

    // ---- shape-clip-reenter -------------------------------------------------------

    @Test
    fun `a clip-path reference re-enters the walk via scope lower in ClipSilhouette mode with visited extended`() {
        val seen = mutableListOf<Pair<SvgNode, Set<String>>>()
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") { circle(cx = 1f, cy = 1f, r = 1f) }
                }
            }
        val style = Style(clipPath = ClipPathValue.Ref(id = "c"))
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f, style = style)
        val scope =
            projectionTestScope(
                doc = doc,
                lower =
                    clipSilhouetteLowering { n, visited ->
                        seen += n to visited
                        null
                    },
            )

        // The clipPath's only child lowers to null -> Hidden -> the circle
        // projects to null, but the point of this test is the re-entry itself.
        ShapeProjection.circle(node = node, scope = scope)

        assertEquals(
            expected = 1,
            actual = seen.size,
            message = "the clipPath's single child must be lowered exactly once",
        )
        assertTrue(
            actual = "c" in seen.single().second,
            message = "visited must be extended by the resolved clip-path ref id",
        )
    }
}
