package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.TextAnchor
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * RED-phase pins for issue #30: `Renderable.localBounds` collapses the
 * 3-way node-local bbox duplication onto the sealed contract.
 *
 * Each per-variant test pins the rect `localBounds` must return:
 * geometry variants (`PathLike`/`Container`/`SlotMarker`) expose their
 * stored `bounds`, `ImageLike` exposes its `dst`, and `TextLike` returns
 * the generous glyph-less estimate it was constructed with. The final
 * test pins that `localBounds` is reachable through a `Renderable`-typed
 * reference (the contract member, not a per-subtype cast).
 *
 * Characterization note: against the issue-30 scaffold these pass
 * immediately — the contract member and delegating getters already
 * exist (the `TextLike.localBounds` default is a placeholder GREEN
 * replaces by threading the real estimate). They lock the byte-for-byte
 * rect contract so the GREEN single-computation refactor cannot drift
 * the returned values. The text-estimate *value* and the 3-site collapse
 * are pinned separately by the existing projection bounds tests.
 */
class RenderableBoundsTest {
    private val unitBox = Rect(0f, 0f, 1f, 1f)
    private val emptyPath = PathData(persistentListOf())
    private val blackFill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f))

    @Test
    fun `PathLike localBounds returns its stroke-outset bounds`() {
        val r: Renderable =
            PathLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                path = emptyPath,
                fill = blackFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = unitBox,
            )
        assertEquals(unitBox, r.localBounds)
    }

    @Test
    fun `Container localBounds returns its union bounds`() {
        val r: Renderable =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(),
                bounds = unitBox,
            )
        assertEquals(unitBox, r.localBounds)
    }

    @Test
    fun `ImageLike localBounds returns its dst rect`() {
        val dst = Rect(2f, 3f, 4f, 5f)
        val r: Renderable =
            ImageLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                source = ImageRef.Unresolved("about:blank"),
                dst = dst,
            )
        assertEquals(dst, r.localBounds)
    }

    @Test
    fun `SlotMarker localBounds returns its placement bounds`() {
        val node =
            SvgCircle(
                nodeId = NodeId.mint(),
                cx = 0f,
                cy = 0f,
                r = 1f,
            )
        val r: Renderable =
            SlotMarker(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                bounds = unitBox,
                node = node,
                underlyingKind = SlotUnderlyingKind.Geometry,
            )
        assertEquals(unitBox, r.localBounds)
    }

    @Test
    fun `TextLike localBounds returns the estimate it was constructed with`() {
        val estimate = Rect(-38f, -8f, 96f, 96f)
        val r: Renderable =
            TextLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                anchor = Point(0f, 0f),
                runs = persistentListOf(),
                textAnchor = TextAnchor.START,
                localBounds = estimate,
            )
        assertEquals(estimate, r.localBounds)
    }

    @Test
    fun `localBounds is reachable through the Renderable interface`() {
        val node =
            SvgCircle(
                nodeId = NodeId.mint(),
                cx = 0f,
                cy = 0f,
                r = 1f,
            )
        val textEstimate = Rect(-38f, -8f, 96f, 96f)
        val imageDst = Rect(2f, 3f, 4f, 5f)
        val variants: List<Renderable> =
            listOf(
                PathLike(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    path = emptyPath,
                    fill = blackFill,
                    fillRule = FillRule.NonZero,
                    stroke = null,
                    bounds = unitBox,
                ),
                Container(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    children = persistentListOf(),
                    bounds = unitBox,
                ),
                ImageLike(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    source = ImageRef.Unresolved("about:blank"),
                    dst = imageDst,
                ),
                TextLike(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    anchor = Point(0f, 0f),
                    runs = persistentListOf(),
                    textAnchor = TextAnchor.START,
                    localBounds = textEstimate,
                ),
                SlotMarker(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    bounds = unitBox,
                    node = node,
                    underlyingKind = SlotUnderlyingKind.Geometry,
                ),
            )

        for (r in variants) {
            // Read through the interface reference: `localBounds` is the
            // contract member. The exhaustive `when` (no `else`) pins that
            // the per-variant answer equals the contract read, so a future
            // variant cannot silently route bounds around the contract.
            val expectedFromVariant =
                when (r) {
                    is PathLike -> r.bounds
                    is Container -> r.bounds
                    is ImageLike -> r.dst
                    is TextLike -> r.localBounds
                    is SlotMarker -> r.bounds
                }
            assertEquals(expectedFromVariant, r.localBounds)
        }
    }
}
