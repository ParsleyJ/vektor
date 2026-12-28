package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)

        val result = ShapeProjection.circle(node, scope).let(::assertNotNull).node

        assertEquals(
            ShapeGeometry.ellipsePath(cx = 5f, cy = 5f, rx = 3f, ry = 3f),
            result.path,
            "circle path must be the ellipse path at (cx, cy, r, r)",
        )
        assertEquals(Rect(2f, 2f, 6f, 6f), result.bounds, "geometry bounds must be (cx-r, cy-r, 2r, 2r)")
    }

    @Test
    fun `a non-positive radius circle projects to null`() {
        val node = Build.circle(cx = 5f, cy = 5f, r = 0f)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)

        assertNull(ShapeProjection.circle(node, scope), "r <= 0 must render nothing")
    }

    // ---- shape-opacity-fold ------------------------------------------------------

    @Test
    fun `element opacity folds into the sole paint's alpha when only fill paints`() {
        val style =
            Style(
                fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
                stroke = Paint.None,
                opacity = 0.5f,
            )
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f, style = style)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)

        val result = ShapeProjection.circle(node, scope).let(::assertNotNull).node

        assertEquals(1f, result.opacity, "PathLike.opacity stays 1 when opacity folds into the single paint")
        val fill = assertIs<ResolvedPaint.Solid>(result.fill, "fill must resolve to a Solid paint")
        assertEquals(0.5f, fill.color.a, 0.001f, "the folded alpha must equal the element opacity")
    }

    @Test
    fun `both fill and stroke paints with opacity below 1 carry PathLike opacity uncomposited`() {
        val style =
            Style(
                fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
                stroke = Paint.Solid(Color.Resolved(0f, 0f, 1f, 1f)),
                strokeWidth = 1f,
                opacity = 0.5f,
            )
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f, style = style)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)

        val result = ShapeProjection.circle(node, scope).let(::assertNotNull).node

        assertEquals(0.5f, result.opacity, "opacity must carry uncomposited on PathLike when both fill and stroke paint")
        val fill = assertIs<ResolvedPaint.Solid>(result.fill, "fill must resolve to a Solid paint")
        assertEquals(1f, fill.color.a, 0.001f, "fill alpha must stay unmultiplied when opacity is carried on PathLike")
    }

    @Test
    fun `a filter reference forces the opacity carry even with a single paint`() {
        val style =
            Style(
                fill = Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
                stroke = Paint.None,
                opacity = 0.5f,
                filter = FilterValue.Inline(persistentListOf()),
            )
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f, style = style)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(node)))
        val scope = projectionTestScope(doc)

        val result = ShapeProjection.circle(node, scope).let(::assertNotNull).node

        assertEquals(0.5f, result.opacity, "a filter reference must force the opacity carry regardless of paint count")
        val fill = assertIs<ResolvedPaint.Solid>(result.fill, "fill must resolve to a Solid paint")
        assertEquals(1f, fill.color.a, 0.001f, "fill alpha must stay unmultiplied when a filter forces the carry")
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
        val style = Style(clipPath = ClipPathValue.Ref("c"))
        val node = Build.circle(cx = 5f, cy = 5f, r = 3f, style = style)
        val scope =
            projectionTestScope(
                doc,
                lower =
                    clipSilhouetteLowering { n, visited ->
                        seen += n to visited
                        null
                    },
            )

        // The clipPath's only child lowers to null -> Hidden -> the circle
        // projects to null, but the point of this test is the re-entry itself.
        ShapeProjection.circle(node, scope)

        assertEquals(1, seen.size, "the clipPath's single child must be lowered exactly once")
        assertTrue("c" in seen.single().second, "visited must be extended by the resolved clip-path ref id")
    }
}
